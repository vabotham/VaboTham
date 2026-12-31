package com.vabotham.server.auth

import com.vabotham.server.config.ServerConfig
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.Closeable
import java.math.BigInteger
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

const val TEST_ISSUER = "https://clerk.vabotham.test"
const val TEST_AUDIENCE = "test-aud"
const val TEST_AZP = "test-azp"
const val TEST_KID_1 = "kid-1"
const val TEST_KID_2 = "kid-2"

object TestJwt {
    private fun unsigned(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return if (bytes.size > 1 && bytes[0] == 0.toByte()) {
            bytes.copyOfRange(1, bytes.size)
        } else {
            bytes
        }
    }

    fun b64url(bytes: ByteArray): String = Base64Url.encode(bytes)

    fun jwksJson(entries: List<Pair<KeyPair, String>>): String {
        return buildJsonObject {
            put(
                "keys",
                kotlinx.serialization.json.JsonArray(
                    entries.map { (pair, kid) ->
                        val pub = pair.public as RSAPublicKey
                        buildJsonObject {
                            put("kty", "RSA")
                            put("use", "sig")
                            put("alg", "RS256")
                            put("kid", kid)
                            put("n", b64url(unsigned(pub.modulus)))
                            put("e", b64url(unsigned(pub.publicExponent)))
                        }
                    },
                ),
            )
        }.toString()
    }

    fun jwksJson(keyPair: KeyPair, kid: String): String = jwksJson(listOf(keyPair to kid))

    fun signRaw(keyPair: KeyPair, headerJson: String, payloadJson: String): String {
        val signingInput = b64url(headerJson.toByteArray(StandardCharsets.UTF_8)) + "." +
            b64url(payloadJson.toByteArray(StandardCharsets.UTF_8))
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keyPair.private)
            update(signingInput.toByteArray(StandardCharsets.UTF_8))
            sign()
        }
        return signingInput + "." + b64url(signature)
    }

    fun signJwt(
        keyPair: KeyPair,
        kid: String,
        payloadJson: String,
        alg: String = "RS256",
    ): String {
        val header = buildJsonObject {
            put("alg", alg)
            put("typ", "JWT")
            put("kid", kid)
        }.toString()
        return signRaw(keyPair, header, payloadJson)
    }

    fun claimsJson(
        issuer: String = TEST_ISSUER,
        sub: String? = "user_abc123",
        email: String? = "test@example.com",
        exp: Long? = 1_760_000_300L,
        nbf: Long? = 1_759_999_995L,
        aud: String? = TEST_AUDIENCE,
        azp: String? = TEST_AZP,
    ): String = buildJsonObject {
        put("iss", issuer)
        if (sub != null) put("sub", sub)
        if (email != null) put("email", email)
        if (exp != null) put("exp", exp)
        if (nbf != null) put("nbf", nbf)
        if (aud != null) put("aud", aud)
        if (azp != null) put("azp", azp)
    }.toString()
}

object TestKeys {
    val key1: KeyPair by lazy { generate() }
    val key2: KeyPair by lazy { generate() }

    private fun generate(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
}

class MockJwksServer(initialBody: String) : Closeable {
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "mock-jwks").apply { isDaemon = true }
    }
    private val httpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    @Volatile
    var body: ByteArray = initialBody.toByteArray(StandardCharsets.UTF_8)

    @Volatile
    var status: Int = 200

    @Volatile
    var delayMillis: Long = 0

    val requestCount = AtomicInteger()

    val url: String
        get() = "http://127.0.0.1:${httpServer.address.port}/.well-known/jwks.json"

    init {
        httpServer.createContext("/.well-known/jwks.json") { exchange ->
            requestCount.incrementAndGet()
            val delay = delayMillis
            if (delay > 0) {
                try {
                    Thread.sleep(delay)
                } catch (_: InterruptedException) {
                }
            }
            val currentStatus = status
            val payload = body
            exchange.responseHeaders.add("Content-Type", "application/json")
            if (currentStatus == 200) {
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            } else {
                exchange.sendResponseHeaders(currentStatus, -1)
                exchange.close()
            }
        }
        httpServer.executor = executor
        httpServer.start()
    }

    fun setJwks(vararg entries: Pair<KeyPair, String>) {
        body = TestJwt.jwksJson(entries.toList()).toByteArray(StandardCharsets.UTF_8)
    }

    override fun close() {
        httpServer.stop(0)
        executor.shutdownNow()
    }
}

fun testConfig(
    jwksUrl: String,
    audience: String = TEST_AUDIENCE,
    azp: String = TEST_AZP,
    trustProxyHops: Int = 0,
    metricsToken: String = "",
): ServerConfig = ServerConfig.fromEnv(
    buildMap {
        put("DATABASE_URL", "postgresql://postgres@localhost:5432/vabotham")
        put("CLERK_ISSUER", TEST_ISSUER)
        put("CLERK_JWKS_URL", jwksUrl)
        put("CLERK_AUDIENCE", audience)
        put("CLERK_AZP", azp)
        put("ALLOWED_ORIGINS", "https://vabotham.com,http://localhost:1420,http://127.0.0.1:3001")
        put("TRUST_PROXY_HOPS", trustProxyHops.toString())
        if (metricsToken.isNotEmpty()) put("METRICS_TOKEN", metricsToken)
    },
)

fun buildTestAuth(
    config: ServerConfig,
    fetcher: JwksFetcher,
    epochClock: () -> Long,
    nanoClock: () -> Long,
): ClerkAuth {
    val verifier = JwtVerifier(config.clerkIssuer, config.clerkAudience, config.clerkAzp)
    val refresher = JwksRefresher(verifier, config.clerkJwksUrl, fetcher, epochClock)
    val limiter = ApiRateLimiter(config.trustProxyHops, nanoClock)
    return ClerkAuth(config, verifier, refresher, limiter, epochClock)
}
