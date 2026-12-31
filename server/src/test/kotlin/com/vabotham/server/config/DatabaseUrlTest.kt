package com.vabotham.server.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DatabaseUrlTest {
    @Test
    fun convertsRailwayUriAndPreservesTlsQueryParams() {
        val parsed = DatabaseUrl.parse(
            "postgresql://neondb_owner:secret@ep-test.us-east-2.aws.neon.tech/neondb?sslmode=require&channel_binding=require",
        )
        assertEquals(
            "jdbc:postgresql://ep-test.us-east-2.aws.neon.tech:5432/neondb?sslmode=require&channel_binding=require&connectTimeout=10",
            parsed.jdbcUrl,
        )
        assertEquals("neondb_owner", parsed.username)
        assertEquals("secret", parsed.password)
    }

    @Test
    fun acceptsPostgresSchemeAndJdbcPassthroughForm() {
        val postgres = DatabaseUrl.parse("postgres://user@db.internal:6543/app?sslmode=require")
        assertEquals("jdbc:postgresql://db.internal:6543/app?sslmode=require&connectTimeout=10", postgres.jdbcUrl)
        assertEquals("user", postgres.username)
        assertNull(postgres.password)

        val jdbc = DatabaseUrl.parse("jdbc:postgresql://db.internal:5432/app?user=u&password=p&sslmode=require")
        assertEquals(
            "jdbc:postgresql://db.internal:5432/app?user=u&password=p&sslmode=require&connectTimeout=10",
            jdbc.jdbcUrl,
        )
        assertNull(jdbc.username)
        assertNull(jdbc.password)
    }

    @Test
    fun requiresTlsForNonLocalHostsAndAllowsStrongerModesOrLoopback() {
        for (mode in listOf("require", "verify-ca", "verify-full", "REQUIRE")) {
            val parsed = DatabaseUrl.parse("postgresql://u:p@db.internal/app?sslmode=$mode")
            assertTrue(parsed.jdbcUrl.contains("sslmode=$mode"))
        }
        val secret = "tls-secret-password"
        for (raw in listOf(
            "postgresql://u:$secret@db.internal/app",
            "postgresql://u:$secret@db.internal/app?sslmode=disable",
            "postgresql://u:$secret@db.internal/app?sslmode=prefer",
            "postgresql://u:$secret@db.internal/app?sslmode=allow",
            "postgresql://u:$secret@db.internal/app?sslmode=require&sslmode=disable",
            "postgresql://u:$secret@db.internal/app?SSLMode=require",
            "postgresql://u:$secret@db.internal/app?SslMode=require",
            "jdbc:postgresql://db.internal:5432/app?user=u&password=p",
        )) {
            val error = assertFailsWith<ConfigException> { DatabaseUrl.parse(raw) }
            assertTrue(error.message.orEmpty().contains("sslmode=require"))
            assertFalse(error.message.orEmpty().contains(secret))
        }
        assertEquals(
            "jdbc:postgresql://localhost:5432/db?connectTimeout=10",
            DatabaseUrl.parse("postgresql://u:p@localhost/db").jdbcUrl,
        )
        assertEquals(
            "jdbc:postgresql://127.0.0.1:5432/db?sslmode=disable&connectTimeout=10",
            DatabaseUrl.parse("postgresql://u:p@127.0.0.1/db?sslmode=disable").jdbcUrl,
        )
        assertEquals(
            "jdbc:postgresql://[::1]:5432/db?connectTimeout=10",
            DatabaseUrl.parse("postgresql://u:p@[::1]/db").jdbcUrl,
        )
    }

    @Test
    fun decodesPercentEncodedCredentialsWithoutTreatingPlusAsSpace() {
        val parsed = DatabaseUrl.parse("postgresql://user%2Bname:p%40ss%3Aword+plus@host/db?sslmode=require")
        assertEquals("user+name", parsed.username)
        assertEquals("p@ss:word+plus", parsed.password)
    }

    @Test
    fun doesNotDuplicateConnectTimeout() {
        val parsed = DatabaseUrl.parse("postgresql://u:p@host/db?sslmode=require&connectTimeout=25")
        assertEquals("jdbc:postgresql://host:5432/db?sslmode=require&connectTimeout=25", parsed.jdbcUrl)
        val upper = DatabaseUrl.parse("postgresql://u:p@host/db?sslmode=require&connecttimeout=25")
        assertEquals("jdbc:postgresql://host:5432/db?sslmode=require&connecttimeout=25", upper.jdbcUrl)
    }

    @Test
    fun handlesHostWithoutPathAndDefaultPort() {
        val parsed = DatabaseUrl.parse("postgresql://u:p@host?sslmode=require")
        assertEquals("jdbc:postgresql://host:5432?sslmode=require&connectTimeout=10", parsed.jdbcUrl)
    }

    @Test
    fun invalidUrlsFailWithoutLeakingCredentials() {
        val secret = "super-secret-password"
        val cases = listOf(
            "",
            "mysql://user:$secret@host/db",
            "postgresql://user:$secret@/db",
            "postgresql://user:$secret@host:99999/db",
            "postgresql://user:$secret@host:abc/db",
            "postgresql://user:$secret@host/db?x=%ZZ",
        )
        for (raw in cases) {
            val error = assertFailsWith<ConfigException> { DatabaseUrl.parse(raw) }
            assertFalse(error.message.orEmpty().contains(secret), "error leaked secret: ${error.message}")
        }
        val badDecode = assertFailsWith<ConfigException> {
            DatabaseUrl.parse("postgresql://user:$secret%ZZ@host/db")
        }
        assertFalse(badDecode.message.orEmpty().contains(secret))
        assertTrue(badDecode.message.orEmpty().isNotEmpty())
    }

    @Test
    fun configValidationRejectsBadDatabaseUrlWithoutLeakingPassword() {
        val secret = "ultra-secret"
        val error = assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(
                mapOf(
                    "DATABASE_URL" to "postgresql://user:$secret@/db",
                    "CLERK_ISSUER" to "https://issuer.example",
                    "CLERK_JWKS_URL" to "https://issuer.example/jwks",
                    "CLERK_AUDIENCE" to "aud-1",
                    "CLERK_AZP" to "azp-1",
                ),
            )
        }
        assertFalse(error.message.orEmpty().contains(secret))
    }
}
