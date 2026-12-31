package com.vabotham.server

import com.vabotham.server.config.ServerConfig
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class HealthTest {
    private val config = ServerConfig(
        databaseUrl = "postgresql://user:pass@localhost:5432/vabotham",
        clerkIssuer = "https://issuer.example",
        clerkJwksUrl = "https://issuer.example/.well-known/jwks.json",
        clerkAudience = "aud-1",
        clerkAzp = "azp-1",
    )

    @Test
    fun healthEndpointReturnsOk() = testApplication {
        application {
            module(config)
        }
        val response = client.get("/health")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(ContentType.Application.Json, response.contentType()?.withoutParameters())
        assertEquals("""{"status":"ok"}""", response.bodyAsText())

        val headResponse = client.head("/health")
        assertEquals(HttpStatusCode.OK, headResponse.status)
        assertEquals(ContentType.Application.Json, headResponse.contentType()?.withoutParameters())
    }
}
