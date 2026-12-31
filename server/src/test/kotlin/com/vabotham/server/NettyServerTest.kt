package com.vabotham.server

import com.vabotham.server.config.ServerConfig
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

class NettyServerTest {
    @Test
    fun realNettyEngineBindsAndServesHealth() {
        val port = ServerSocket(0).use { it.localPort }
        val config = ServerConfig(
            databaseUrl = "postgresql://user:pass@localhost:5432/vabotham",
            clerkIssuer = "https://issuer.example",
            clerkJwksUrl = "https://issuer.example/.well-known/jwks.json",
            clerkAudience = "aud-1",
            clerkAzp = "azp-1",
            bindHost = "127.0.0.1",
            bindPort = port,
        )
        val server = embeddedServer(Netty, port = port, host = "127.0.0.1") {
            module(config)
        }
        server.start(wait = false)
        try {
            val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
            val response = client.send(
                HttpRequest.newBuilder(URI("http://127.0.0.1:$port/health"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(200, response.statusCode())
            assertEquals("""{"status":"ok"}""", response.body())
        } finally {
            server.stop(gracePeriodMillis = 0, timeoutMillis = 5_000)
        }
    }
}
