package com.vabotham.server.valkey

import com.vabotham.server.config.ServerConfig
import redis.clients.jedis.DefaultJedisClientConfig
import redis.clients.jedis.HostAndPort
import redis.clients.jedis.JedisPubSub
import redis.clients.jedis.RedisClient
import redis.clients.jedis.RedisClusterClient
import redis.clients.jedis.SslOptions
import redis.clients.jedis.UnifiedJedis
import redis.clients.jedis.params.SetParams
import redis.clients.jedis.util.JedisURIHelper
import java.io.Closeable
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal fun hmacSecretKey(secret: String): SecretKeySpec {
    require(secret.isNotBlank()) { "Valkey HMAC secret must not be blank" }
    return SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256")
}

internal fun hmacSha256UrlSafe(secretKey: SecretKeySpec, value: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(secretKey)
    val digest = mac.doFinal(value.toByteArray(StandardCharsets.UTF_8))
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

/** Minimal Valkey/Redis operations needed by rate limiting, SSE pub/sub, and alert dedupe. */
interface ValkeyStore : Closeable {
    fun evalRateLimit(
        script: String,
        key: String,
        capacity: String,
        refillPerSec: String,
        consume: String,
        idleTtlMs: String,
    ): LongArray

    fun setIfAbsent(key: String, value: String, ttlMillis: Long): Boolean

    fun setWithTtl(key: String, value: String, ttlMillis: Long)

    fun exists(key: String): Boolean

    fun ping(): String

    fun publish(channel: String, message: String): Long

    fun subscribe(listener: JedisPubSub, vararg channels: String)
}

/**
 * Production Jedis 8.x adapter supporting both standalone Redis/Valkey (`redis://` / `rediss://`)
 * and AWS ElastiCache Serverless Cluster Mode (`REDIS_CLUSTER=true`).
 */
class JedisValkeyStore(
    private val commandClient: UnifiedJedis,
    private val subscriberClient: UnifiedJedis,
) : ValkeyStore {
    override fun evalRateLimit(
        script: String,
        key: String,
        capacity: String,
        refillPerSec: String,
        consume: String,
        idleTtlMs: String,
    ): LongArray {
        val raw = commandClient.eval(
            script,
            listOf(key),
            listOf(capacity, refillPerSec, consume, idleTtlMs),
        )
        val list = raw as? List<*>
            ?: throw IllegalStateException("Unexpected Valkey eval result type: ${raw?.javaClass?.name}")
        if (list.size < 2) {
            throw IllegalStateException("Unexpected Valkey eval result size: ${list.size}")
        }
        return longArrayOf(
            (list[0] as Number).toLong(),
            (list[1] as Number).toLong(),
        )
    }

    override fun setIfAbsent(key: String, value: String, ttlMillis: Long): Boolean =
        commandClient.set(key, value, SetParams().nx().px(ttlMillis)) == "OK"

    override fun setWithTtl(key: String, value: String, ttlMillis: Long) {
        commandClient.set(key, value, SetParams().px(ttlMillis))
    }

    override fun exists(key: String): Boolean =
        commandClient.exists(key)

    override fun ping(): String = commandClient.ping()

    override fun publish(channel: String, message: String): Long =
        commandClient.publish(channel, message)

    override fun subscribe(listener: JedisPubSub, vararg channels: String) {
        subscriberClient.subscribe(listener, *channels)
    }

    override fun close() {
        var firstError: Throwable? = null
        try {
            subscriberClient.close()
        } catch (t: Throwable) {
            firstError = t
        }
        try {
            commandClient.close()
        } catch (t: Throwable) {
            if (firstError == null) firstError = t
        }
        if (firstError != null) throw firstError
    }

    companion object {
        fun fromConfig(config: ServerConfig): JedisValkeyStore {
            require(config.redisUrl.isNotBlank()) { "REDIS_URL must be configured" }
            val uri = URI.create(config.redisUrl)
            val host = uri.host ?: throw IllegalArgumentException("REDIS_URL missing host")
            val port = if (uri.port > 0) uri.port else 6379
            val useTls = uri.scheme.equals("rediss", ignoreCase = true)
            val user = JedisURIHelper.getUser(uri)
            val password = JedisURIHelper.getPassword(uri)
            val dbIndex = if (!config.redisCluster && JedisURIHelper.hasDbIndex(uri)) {
                JedisURIHelper.getDBIndex(uri)
            } else {
                0
            }

            fun buildClient(): UnifiedJedis {
                val clientConfigBuilder = DefaultJedisClientConfig.builder()
                    .connectionTimeoutMillis(DEFAULT_CONNECT_TIMEOUT_MS)
                    .socketTimeoutMillis(DEFAULT_SOCKET_TIMEOUT_MS)
                if (user != null) clientConfigBuilder.user(user)
                if (password != null) clientConfigBuilder.password(password)
                if (!config.redisCluster && dbIndex != 0) clientConfigBuilder.database(dbIndex)
                if (useTls) {
                    @Suppress("DEPRECATION")
                    clientConfigBuilder.ssl(true)
                    clientConfigBuilder.sslOptions(SslOptions.defaults())
                }
                val clientConfig = clientConfigBuilder.build()
                val endpoint = HostAndPort(host, port)
                return if (config.redisCluster) {
                    RedisClusterClient.builder()
                        .nodes(setOf(endpoint))
                        .clientConfig(clientConfig)
                        .build()
                } else {
                    RedisClient.builder()
                        .hostAndPort(endpoint)
                        .clientConfig(clientConfig)
                        .build()
                }
            }

            val commands = buildClient()
            val subscriber = try {
                buildClient()
            } catch (t: Throwable) {
                try {
                    commands.close()
                } catch (_: Throwable) {
                }
                throw t
            }
            val store = JedisValkeyStore(commands, subscriber)
            try {
                val pong = store.ping()
                if (!pong.equals("PONG", ignoreCase = true)) {
                    throw IllegalStateException("Unexpected Valkey PING response: $pong")
                }
            } catch (t: Throwable) {
                try {
                    store.close()
                } catch (_: Throwable) {
                }
                throw t
            }
            return store
        }

        private const val DEFAULT_CONNECT_TIMEOUT_MS = 2_000
        private const val DEFAULT_SOCKET_TIMEOUT_MS = 2_000
    }
}
