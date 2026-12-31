package com.vabotham.server.config

import java.io.File

class ConfigException(message: String) : RuntimeException(message)

/**
 * Runtime server configuration.
 *
 * Required: DATABASE_URL, CLERK_ISSUER, CLERK_JWKS_URL.
 * Optional: CLERK_AUDIENCE, CLERK_AZP, CLERK_SECRET_KEY, PORT, SERVER_ADDR, ALLOWED_ORIGINS,
 * MAX_BODY_BYTES, TRUST_PROXY_HOPS, ALERT_WEBHOOK_URL, METRICS_TOKEN,
 * DB_POOL_SIZE, MIGRATE_ON_STARTUP, INSTANCE_ID,
 * REDIS_URL, REDIS_CLUSTER, REDIS_IP_HMAC_SECRET, REDIS_FAIL_OPEN,
 * PURGE_RETENTION_DAYS.
 */
data class ServerConfig(
    val databaseUrl: String,
    val clerkIssuer: String,
    val clerkJwksUrl: String,
    val clerkAudience: String = "",
    val clerkAzp: String = "",
    val clerkSecretKey: String = "",
    val bindHost: String = "127.0.0.1",
    val bindPort: Int = 3001,
    val allowedOrigins: List<String> = DEFAULT_ALLOWED_ORIGINS,
    val maxBodyBytes: Long = DEFAULT_MAX_BODY_BYTES,
    val trustProxyHops: Int = 0,
    val alertWebhookUrl: String = "",
    val metricsToken: String = "",
    val dbPoolSize: Int = DEFAULT_DB_POOL_SIZE,
    val migrateOnStartup: Boolean = true,
    val instanceId: String = DEFAULT_INSTANCE_ID,
    val redisUrl: String = "",
    val redisCluster: Boolean = false,
    val redisIpHmacSecret: String = "",
    val redisFailOpen: Boolean = true,
    val purgeRetentionDays: Int = DEFAULT_PURGE_RETENTION_DAYS,
) {
    override fun toString(): String =
        "ServerConfig(clerkIssuer=$clerkIssuer, bindHost=$bindHost, bindPort=$bindPort, " +
            "dbPoolSize=$dbPoolSize, migrateOnStartup=$migrateOnStartup, instanceId=$instanceId, " +
            "purgeRetentionDays=$purgeRetentionDays, " +
            "hasClerkSecret=${clerkSecretKey.isNotBlank()}, hasAlertWebhook=${alertWebhookUrl.isNotBlank()}, " +
            "hasMetricsToken=${metricsToken.isNotBlank()}, hasRedisUrl=${redisUrl.isNotBlank()}, " +
            "redisCluster=$redisCluster, redisFailOpen=$redisFailOpen, " +
            "hasRedisIpHmacSecret=${redisIpHmacSecret.isNotBlank()})"

    companion object {
        const val DEFAULT_MAX_BODY_BYTES = 256L * 1024
        const val MIN_MAX_BODY_BYTES = 16L * 1024
        const val MAX_MAX_BODY_BYTES = 10L * 1024 * 1024
        const val TRELLO_MAX_BODY_BYTES = 2L * 1024 * 1024
        const val TELEMETRY_MAX_BODY_BYTES = 16L * 1024
        const val MAX_PROXY_HOPS = 10
        const val DEFAULT_DB_POOL_SIZE = 8
        const val MIN_DB_POOL_SIZE = 1
        const val MAX_DB_POOL_SIZE = 50
        const val DEFAULT_INSTANCE_ID = "local"
        const val MIN_REDIS_HMAC_SECRET_LEN = 16
        const val DEFAULT_PURGE_RETENTION_DAYS = 30
        const val MIN_PURGE_RETENTION_DAYS = 1
        const val MAX_PURGE_RETENTION_DAYS = 3650
        val DEFAULT_ALLOWED_ORIGINS = listOf("https://vabotham.com")

        /**
         * Loads local gitignored .env files without ever overriding real process environment values.
         * First file wins for missing keys.
         */
        val DEFAULT_ENV_FILES = listOf("server/.env", ".env")

        /** Pure env-map parser for deterministic tests and fail-fast startup validation. */
        fun fromEnv(env: Map<String, String>): ServerConfig {
            fun get(key: String): String = env[key].orEmpty()

            val databaseUrl = get("DATABASE_URL")
            if (databaseUrl.isEmpty()) throw ConfigException("DATABASE_URL must be set")
            val clerkIssuer = get("CLERK_ISSUER")
            val clerkJwksUrl = get("CLERK_JWKS_URL")
            if (clerkIssuer.isEmpty() || clerkJwksUrl.isEmpty()) {
                throw ConfigException("CLERK_ISSUER and CLERK_JWKS_URL must be set")
            }
            val clerkAudience = get("CLERK_AUDIENCE").trim()
            val clerkAzp = get("CLERK_AZP").trim()
            // Validate/normalize the URI at config load time (no DB contact, no secret in error text).
            DatabaseUrl.parse(databaseUrl)

            var bindHost = "127.0.0.1"
            var bindPort = 3001
            val serverAddr = get("SERVER_ADDR")
            if (serverAddr.isNotEmpty()) {
                val colon = serverAddr.lastIndexOf(':')
                if (colon <= 0 || colon + 1 >= serverAddr.length) {
                    throw ConfigException("SERVER_ADDR must be host:port")
                }
                bindHost = serverAddr.substring(0, colon)
                val portText = serverAddr.substring(colon + 1)
                val port = portText.toIntOrNull() ?: throw ConfigException("invalid SERVER_ADDR port")
                if (port !in 1..65535) throw ConfigException("SERVER_ADDR port out of range")
                bindPort = port
            } else {
                val portText = get("PORT")
                if (portText.isNotEmpty()) {
                    val port = portText.toIntOrNull() ?: throw ConfigException("invalid PORT")
                    if (port !in 1..65535) throw ConfigException("PORT out of range")
                    bindHost = "0.0.0.0"
                    bindPort = port
                }
            }

            val maxBodyRaw = get("MAX_BODY_BYTES")
            val maxBodyBytes = if (maxBodyRaw.isEmpty()) {
                DEFAULT_MAX_BODY_BYTES
            } else {
                val parsed = maxBodyRaw.toLongOrNull() ?: throw ConfigException("invalid MAX_BODY_BYTES")
                if (parsed !in MIN_MAX_BODY_BYTES..MAX_MAX_BODY_BYTES) {
                    throw ConfigException("MAX_BODY_BYTES must be between $MIN_MAX_BODY_BYTES and $MAX_MAX_BODY_BYTES")
                }
                parsed
            }

            val hopsRaw = get("TRUST_PROXY_HOPS")
            val trustProxyHops = if (hopsRaw.isEmpty()) {
                0
            } else {
                val parsed = hopsRaw.toIntOrNull() ?: throw ConfigException("invalid TRUST_PROXY_HOPS")
                if (parsed !in 0..MAX_PROXY_HOPS) {
                    throw ConfigException("TRUST_PROXY_HOPS must be between 0 and $MAX_PROXY_HOPS")
                }
                parsed
            }

            val originsRaw = get("ALLOWED_ORIGINS").trim()
            val allowedOrigins = if (originsRaw.isEmpty()) {
                DEFAULT_ALLOWED_ORIGINS
            } else {
                originsRaw
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }
            if (allowedOrigins.isEmpty()) {
                throw ConfigException("ALLOWED_ORIGINS must contain at least one origin")
            }

            val poolRaw = get("DB_POOL_SIZE").trim()
            val dbPoolSize = if (poolRaw.isEmpty()) {
                DEFAULT_DB_POOL_SIZE
            } else {
                val parsed = poolRaw.toIntOrNull() ?: throw ConfigException("invalid DB_POOL_SIZE")
                if (parsed !in MIN_DB_POOL_SIZE..MAX_DB_POOL_SIZE) {
                    throw ConfigException("DB_POOL_SIZE must be between $MIN_DB_POOL_SIZE and $MAX_DB_POOL_SIZE")
                }
                parsed
            }

            val migrateOnStartup = parseBoolFlag(
                raw = get("MIGRATE_ON_STARTUP").trim(),
                default = true,
                name = "MIGRATE_ON_STARTUP",
            )

            val instanceIdRaw = get("INSTANCE_ID").trim()
            val instanceId = if (instanceIdRaw.isNotEmpty()) {
                sanitizeInstanceId(instanceIdRaw) ?: throw ConfigException("invalid INSTANCE_ID")
            } else {
                resolveDefaultInstanceId(env)
            }

            val redisUrl = get("REDIS_URL").trim()
            val redisCluster = parseBoolFlag(get("REDIS_CLUSTER").trim(), default = false, name = "REDIS_CLUSTER")
            val redisFailOpen = parseBoolFlag(get("REDIS_FAIL_OPEN").trim(), default = true, name = "REDIS_FAIL_OPEN")
            val redisIpHmacSecret = get("REDIS_IP_HMAC_SECRET").trim()
            if (redisCluster && redisUrl.isEmpty()) {
                throw ConfigException("REDIS_CLUSTER=true requires REDIS_URL")
            }
            if (redisUrl.isNotEmpty()) {
                validateRedisUrl(redisUrl, redisCluster)
                if (redisIpHmacSecret.length < MIN_REDIS_HMAC_SECRET_LEN) {
                    throw ConfigException("REDIS_IP_HMAC_SECRET must be at least $MIN_REDIS_HMAC_SECRET_LEN characters when REDIS_URL is set")
                }
            }

            val purgeRaw = get("PURGE_RETENTION_DAYS").trim()
            val purgeRetentionDays = if (purgeRaw.isEmpty()) {
                DEFAULT_PURGE_RETENTION_DAYS
            } else {
                val parsed = purgeRaw.toIntOrNull() ?: throw ConfigException("invalid PURGE_RETENTION_DAYS")
                if (parsed !in MIN_PURGE_RETENTION_DAYS..MAX_PURGE_RETENTION_DAYS) {
                    throw ConfigException(
                        "PURGE_RETENTION_DAYS must be between $MIN_PURGE_RETENTION_DAYS and $MAX_PURGE_RETENTION_DAYS",
                    )
                }
                parsed
            }

            return ServerConfig(
                databaseUrl = databaseUrl,
                clerkIssuer = clerkIssuer,
                clerkJwksUrl = clerkJwksUrl,
                clerkAudience = clerkAudience,
                clerkAzp = clerkAzp,
                clerkSecretKey = get("CLERK_SECRET_KEY").trim(),
                bindHost = bindHost,
                bindPort = bindPort,
                allowedOrigins = allowedOrigins,
                maxBodyBytes = maxBodyBytes,
                trustProxyHops = trustProxyHops,
                alertWebhookUrl = get("ALERT_WEBHOOK_URL"),
                metricsToken = get("METRICS_TOKEN").trim(),
                dbPoolSize = dbPoolSize,
                migrateOnStartup = migrateOnStartup,
                instanceId = instanceId,
                redisUrl = redisUrl,
                redisCluster = redisCluster,
                redisIpHmacSecret = redisIpHmacSecret,
                redisFailOpen = redisFailOpen,
                purgeRetentionDays = purgeRetentionDays,
            )
        }

        private fun parseBoolFlag(raw: String, default: Boolean, name: String): Boolean =
            when {
                raw.isEmpty() -> default
                raw.equals("true", ignoreCase = true) -> true
                raw.equals("false", ignoreCase = true) -> false
                else -> throw ConfigException("$name must be 'true' or 'false'")
            }

        private fun validateRedisUrl(url: String, cluster: Boolean) {
            val uri = try {
                java.net.URI(url)
            } catch (_: Exception) {
                throw ConfigException("invalid REDIS_URL")
            }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "redis" && scheme != "rediss") {
                throw ConfigException("REDIS_URL scheme must be redis or rediss")
            }
            if (uri.host.isNullOrBlank()) {
                throw ConfigException("REDIS_URL must include host")
            }
            if (uri.port != -1 && uri.port !in 1..65535) {
                throw ConfigException("REDIS_URL port out of range")
            }
            val userInfo = uri.rawUserInfo
            if (userInfo != null && ':' !in userInfo) {
                throw ConfigException("REDIS_URL userinfo must include ':' before password")
            }
            val path = uri.path.orEmpty().removePrefix("/")
            if (path.isNotEmpty()) {
                val dbIdx = path.toIntOrNull() ?: throw ConfigException("invalid REDIS_URL database index")
                if (dbIdx < 0) throw ConfigException("REDIS_URL database index must be non-negative")
                if (cluster && dbIdx != 0) {
                    throw ConfigException("REDIS_CLUSTER=true cannot use non-zero database index in REDIS_URL")
                }
            }
        }

        private fun sanitizeInstanceId(raw: String): String? =
            raw.filter { it.isLetterOrDigit() || it in "._-" }.take(48).ifEmpty { null }

        private fun resolveDefaultInstanceId(env: Map<String, String>): String {
            val fromHostname = env["HOSTNAME"]?.trim().orEmpty()
            if (fromHostname.isNotEmpty()) {
                sanitizeInstanceId(fromHostname)?.let { return it }
            }
            val host = try {
                java.net.InetAddress.getLocalHost().hostName
            } catch (_: Exception) {
                ""
            }
            return if (host.isNotBlank()) sanitizeInstanceId(host) ?: DEFAULT_INSTANCE_ID else DEFAULT_INSTANCE_ID
        }

        /** Production/runtime entry point: OS env always wins over optional local .env files. */
        fun fromProcessEnv(
            env: Map<String, String> = System.getenv(),
            envFiles: List<String> = DEFAULT_ENV_FILES,
        ): ServerConfig = fromEnv(DotEnv.load(envFiles, env))
    }
}

object DotEnv {
    fun load(
        paths: List<String>,
        baseEnv: Map<String, String> = System.getenv(),
    ): Map<String, String> {
        val merged = LinkedHashMap<String, String>(baseEnv)
        for (path in paths) {
            val file = File(path)
            if (!file.isFile) continue
            val lines = try {
                file.readLines(Charsets.UTF_8)
            } catch (_: Exception) {
                continue
            }
            for (line in lines) {
                val (key, value) = parseLine(line) ?: continue
                if (!merged.containsKey(key)) merged[key] = value
            }
        }
        return merged
    }

    internal fun parseLine(line: String): Pair<String, String>? {
        var trimmed = line.trim(' ', '\t', '\r')
        if (trimmed.isEmpty() || trimmed.startsWith('#')) return null
        if (trimmed.startsWith("export ")) {
            trimmed = trimmed.substring(7).trim(' ', '\t', '\r')
        }
        val eq = trimmed.indexOf('=')
        if (eq <= 0) return null
        val key = trimmed.substring(0, eq).trim(' ', '\t', '\r')
        if (key.isEmpty()) return null
        var value = trimmed.substring(eq + 1).trim(' ', '\t', '\r')
        if (value.length >= 2 &&
            ((value.first() == '"' && value.last() == '"') ||
                (value.first() == '\'' && value.last() == '\''))
        ) {
            value = value.substring(1, value.length - 1)
        }
        return key to value
    }
}
