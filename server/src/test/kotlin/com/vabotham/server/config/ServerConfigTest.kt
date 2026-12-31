package com.vabotham.server.config

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ServerConfigTest {
    private val required = mapOf(
        "DATABASE_URL" to "postgresql://user:pass@db.internal:5432/vabotham?sslmode=require",
        "CLERK_ISSUER" to "https://issuer.example",
        "CLERK_JWKS_URL" to "https://issuer.example/.well-known/jwks.json",
    )

    @Test
    fun defaultsMatchContract() {
        val cfg = ServerConfig.fromEnv(required)
        assertEquals("127.0.0.1", cfg.bindHost)
        assertEquals(3001, cfg.bindPort)
        assertEquals(ServerConfig.DEFAULT_ALLOWED_ORIGINS, cfg.allowedOrigins)
        assertEquals(listOf("https://vabotham.com"), cfg.allowedOrigins)
        assertEquals(262_144L, cfg.maxBodyBytes)
        assertEquals(0, cfg.trustProxyHops)
        assertEquals("", cfg.clerkAudience)
        assertEquals("", cfg.clerkAzp)
        assertEquals("", cfg.metricsToken)
        assertEquals(ServerConfig.DEFAULT_DB_POOL_SIZE, cfg.dbPoolSize)
        assertEquals(true, cfg.migrateOnStartup)
        assertTrue(cfg.instanceId.isNotBlank())
    }

    @Test
    fun dbPoolSizeMigrateFlagAndInstanceIdValidateAndFailLoudly() {
        val custom = ServerConfig.fromEnv(
            required + mapOf(
                "DB_POOL_SIZE" to "4",
                "MIGRATE_ON_STARTUP" to "false",
                "INSTANCE_ID" to "ec2-node 1/prod",
            ),
        )
        assertEquals(4, custom.dbPoolSize)
        assertEquals(false, custom.migrateOnStartup)
        assertEquals("ec2-node1prod", custom.instanceId)

        assertEquals(1, ServerConfig.fromEnv(required + ("DB_POOL_SIZE" to "1")).dbPoolSize)
        assertEquals(50, ServerConfig.fromEnv(required + ("DB_POOL_SIZE" to "50")).dbPoolSize)
        for (bad in listOf("0", "-1", "51", "pool")) {
            val err = assertFailsWith<ConfigException> {
                ServerConfig.fromEnv(required + ("DB_POOL_SIZE" to bad))
            }
            assertTrue(err.message.orEmpty().contains("DB_POOL_SIZE"))
        }

        assertEquals(true, ServerConfig.fromEnv(required + ("MIGRATE_ON_STARTUP" to "TRUE")).migrateOnStartup)
        val badMigrate = assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("MIGRATE_ON_STARTUP" to "yes"))
        }
        assertTrue(badMigrate.message.orEmpty().contains("MIGRATE_ON_STARTUP"))

        val fromHostname = ServerConfig.fromEnv(required + ("HOSTNAME" to "node-2a"))
        assertEquals("node-2a", fromHostname.instanceId)

        val badInstance = assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("INSTANCE_ID" to "!!!"))
        }
        assertTrue(badInstance.message.orEmpty().contains("INSTANCE_ID"))
    }

    @Test
    fun requiredVariablesFailFast() {
        assertEquals(
            "DATABASE_URL must be set",
            assertFailsWith<ConfigException> { ServerConfig.fromEnv(required - "DATABASE_URL") }.message,
        )
        assertEquals(
            "CLERK_ISSUER and CLERK_JWKS_URL must be set",
            assertFailsWith<ConfigException> { ServerConfig.fromEnv(required - "CLERK_ISSUER") }.message,
        )
        assertEquals(
            "CLERK_ISSUER and CLERK_JWKS_URL must be set",
            assertFailsWith<ConfigException> { ServerConfig.fromEnv(required - "CLERK_JWKS_URL") }.message,
        )
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("DATABASE_URL" to "mysql://user:pass@host/db"))
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("DATABASE_URL" to "postgresql://user:pass@db.internal/db"))
        }
    }

    @Test
    fun portBindsAllInterfacesAndValidatesRange() {
        val cfg = ServerConfig.fromEnv(required + ("PORT" to "8080"))
        assertEquals("0.0.0.0", cfg.bindHost)
        assertEquals(8080, cfg.bindPort)

        assertFailsWith<ConfigException> { ServerConfig.fromEnv(required + ("PORT" to "abc")) }
        assertFailsWith<ConfigException> { ServerConfig.fromEnv(required + ("PORT" to "0")) }
        assertFailsWith<ConfigException> { ServerConfig.fromEnv(required + ("PORT" to "65536")) }
    }

    @Test
    fun serverAddrOverridesPort() {
        val cfg = ServerConfig.fromEnv(required + mapOf("SERVER_ADDR" to "127.0.0.1:4000", "PORT" to "bad"))
        assertEquals("127.0.0.1", cfg.bindHost)
        assertEquals(4000, cfg.bindPort)

        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("SERVER_ADDR" to "127.0.0.1"))
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("SERVER_ADDR" to ":4000"))
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("SERVER_ADDR" to "127.0.0.1:0"))
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("SERVER_ADDR" to "127.0.0.1:abc"))
        }
    }

    @Test
    fun originsAreCommaSeparatedAndTrimmed() {
        val cfg = ServerConfig.fromEnv(
            required + ("ALLOWED_ORIGINS" to " http://localhost:1420 , ,https://app.example "),
        )
        assertEquals(listOf("http://localhost:1420", "https://app.example"), cfg.allowedOrigins)
        assertEquals(
            ServerConfig.DEFAULT_ALLOWED_ORIGINS,
            ServerConfig.fromEnv(required + ("ALLOWED_ORIGINS" to "   ")).allowedOrigins,
        )
        val error = assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("ALLOWED_ORIGINS" to " , "))
        }
        assertTrue(error.message.orEmpty().contains("ALLOWED_ORIGINS"))
    }

    @Test
    fun maxBodyBytesValidatesRangeAndFailsLoudly() {
        assertEquals(
            ServerConfig.MIN_MAX_BODY_BYTES,
            ServerConfig.fromEnv(required + ("MAX_BODY_BYTES" to "16384")).maxBodyBytes,
        )
        assertEquals(
            ServerConfig.MAX_MAX_BODY_BYTES,
            ServerConfig.fromEnv(required + ("MAX_BODY_BYTES" to "10485760")).maxBodyBytes,
        )
        assertEquals(
            300_000L,
            ServerConfig.fromEnv(required + ("MAX_BODY_BYTES" to "300000")).maxBodyBytes,
        )
        for (bad in listOf("1", "999999999", "12MiB", "-1")) {
            val error = assertFailsWith<ConfigException> {
                ServerConfig.fromEnv(required + ("MAX_BODY_BYTES" to bad))
            }
            assertTrue(error.message.orEmpty().contains("MAX_BODY_BYTES"))
        }
    }

    @Test
    fun trustProxyHopsValidatesRangeAndFailsLoudly() {
        assertEquals(0, ServerConfig.fromEnv(required + ("TRUST_PROXY_HOPS" to "0")).trustProxyHops)
        assertEquals(10, ServerConfig.fromEnv(required + ("TRUST_PROXY_HOPS" to "10")).trustProxyHops)
        assertEquals(2, ServerConfig.fromEnv(required + ("TRUST_PROXY_HOPS" to "2")).trustProxyHops)
        for (bad in listOf("-3", "99", "proxy")) {
            val error = assertFailsWith<ConfigException> {
                ServerConfig.fromEnv(required + ("TRUST_PROXY_HOPS" to bad))
            }
            assertTrue(error.message.orEmpty().contains("TRUST_PROXY_HOPS"))
        }
    }

    @Test
    fun audienceAndAzpAreOptionalAndTrimmed() {
        val unset = ServerConfig.fromEnv(required)
        assertEquals("", unset.clerkAudience)
        assertEquals("", unset.clerkAzp)

        val blank = ServerConfig.fromEnv(required + mapOf("CLERK_AUDIENCE" to "   ", "CLERK_AZP" to ""))
        assertEquals("", blank.clerkAudience)
        assertEquals("", blank.clerkAzp)

        val cfg = ServerConfig.fromEnv(
            required + mapOf("CLERK_AUDIENCE" to " aud-1 ", "CLERK_AZP" to " azp-1 "),
        )
        assertEquals("aud-1", cfg.clerkAudience)
        assertEquals("azp-1", cfg.clerkAzp)
    }

    @Test
    fun metricsTokenTrimsAndIsRedactedInToString() {
        val blank = ServerConfig.fromEnv(required + ("METRICS_TOKEN" to "   "))
        assertEquals("", blank.metricsToken)
        assertTrue(blank.toString().contains("hasMetricsToken=false"))

        val configured = ServerConfig.fromEnv(required + ("METRICS_TOKEN" to "  super-secret-metrics-tok  "))
        assertEquals("super-secret-metrics-tok", configured.metricsToken)
        assertTrue(configured.toString().contains("hasMetricsToken=true"))
        assertTrue(!configured.toString().contains("super-secret-metrics-tok"))
    }

    @Test
    fun redisConfigurationValidatesFailLoudlyAndRedactsSecrets() {
        val defaults = ServerConfig.fromEnv(required)
        assertEquals("", defaults.redisUrl)
        assertEquals(false, defaults.redisCluster)
        assertEquals("", defaults.redisIpHmacSecret)
        assertEquals(true, defaults.redisFailOpen)

        val validCluster = ServerConfig.fromEnv(
            required + mapOf(
                "REDIS_URL" to "rediss://default:secret-pass@valkey.internal:6379",
                "REDIS_CLUSTER" to "true",
                "REDIS_IP_HMAC_SECRET" to "0123456789abcdef",
                "REDIS_FAIL_OPEN" to "false",
            ),
        )
        assertTrue(validCluster.redisCluster)
        assertEquals(false, validCluster.redisFailOpen)
        assertTrue(!validCluster.toString().contains("secret-pass"))
        assertTrue(!validCluster.toString().contains("0123456789abcdef"))

        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("REDIS_CLUSTER" to "true"))
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(
                required + mapOf(
                    "REDIS_URL" to "rediss://valkey.internal:6379",
                    "REDIS_IP_HMAC_SECRET" to "short",
                ),
            )
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(
                required + mapOf(
                    "REDIS_URL" to "rediss://valkey.internal:6379/1",
                    "REDIS_CLUSTER" to "true",
                    "REDIS_IP_HMAC_SECRET" to "0123456789abcdef",
                ),
            )
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(
                required + mapOf(
                    "REDIS_URL" to "http://valkey.internal:6379",
                    "REDIS_IP_HMAC_SECRET" to "0123456789abcdef",
                ),
            )
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(
                required + mapOf(
                    "REDIS_URL" to "redis://useronly@valkey.internal:6379",
                    "REDIS_IP_HMAC_SECRET" to "0123456789abcdef",
                ),
            )
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("REDIS_CLUSTER" to "maybe"))
        }
        assertFailsWith<ConfigException> {
            ServerConfig.fromEnv(required + ("REDIS_FAIL_OPEN" to "maybe"))
        }
    }

    @Test
    fun purgeRetentionDaysValidatesAndFailsLoudly() {
        assertEquals(30, ServerConfig.fromEnv(required).purgeRetentionDays)
        assertEquals(1, ServerConfig.fromEnv(required + ("PURGE_RETENTION_DAYS" to "1")).purgeRetentionDays)
        assertEquals(3650, ServerConfig.fromEnv(required + ("PURGE_RETENTION_DAYS" to "3650")).purgeRetentionDays)
        for (bad in listOf("0", "-5", "3651", "weeks")) {
            assertFailsWith<ConfigException> {
                ServerConfig.fromEnv(required + ("PURGE_RETENTION_DAYS" to bad))
            }
        }
    }

    @Test
    fun dotEnvLoadsWithoutOverridingRealEnvAndPreservesAmpersands() {
        val dir = Files.createTempDirectory("vabotham-env-test").toFile()
        try {
            val first = java.io.File(dir, "first.env")
            val second = java.io.File(dir, "second.env")
            first.writeText(
                """
                # comment
                export DATABASE_URL="postgresql://user:pass@host/db?sslmode=require&channel_binding=require"
                CLERK_ISSUER='https://from-file.example'
                CLERK_JWKS_URL=https://from-file.example/jwks.json
                CLERK_AUDIENCE=aud-from-first
                CLERK_AZP=azp-from-first
                EMPTY=
                """.trimIndent(),
            )
            second.writeText(
                """
                DATABASE_URL=postgresql://ignored
                CLERK_JWKS_URL=https://should-not-win.example/jwks.json
                CLERK_ISSUER=https://should-not-win.example
                CLERK_AUDIENCE=aud-from-second
                """.trimIndent(),
            )

            val merged = DotEnv.load(
                paths = listOf(first.absolutePath, second.absolutePath),
                baseEnv = mapOf("CLERK_ISSUER" to "https://from-process.example"),
            )
            assertEquals(
                "postgresql://user:pass@host/db?sslmode=require&channel_binding=require",
                merged["DATABASE_URL"],
            )
            assertEquals("https://from-process.example", merged["CLERK_ISSUER"])
            assertEquals("https://from-file.example/jwks.json", merged["CLERK_JWKS_URL"])
            assertEquals("aud-from-first", merged["CLERK_AUDIENCE"])
            assertEquals("", merged["EMPTY"])
            assertTrue(DotEnv.load(listOf("missing.env"), emptyMap()).isEmpty())

            val cfg = ServerConfig.fromProcessEnv(
                env = emptyMap(),
                envFiles = listOf(first.absolutePath),
            )
            assertTrue(cfg.databaseUrl.contains("channel_binding=require"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
