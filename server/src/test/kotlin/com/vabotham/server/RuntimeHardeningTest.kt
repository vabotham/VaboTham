package com.vabotham.server

import com.vabotham.server.config.ConfigException
import com.vabotham.server.config.ServerConfig
import com.vabotham.server.db.Database
import com.vabotham.server.db.Migrations
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RuntimeHardeningTest {
    @Test
    fun parseCliModeAcceptsServeAndMigrateOnly() {
        assertEquals(ServerCliMode.SERVE, parseCliMode(emptyArray()))
        assertEquals(ServerCliMode.MIGRATE_ONLY, parseCliMode(arrayOf("--migrate-only")))
        assertEquals(ServerCliMode.PURGE_DELETED, parseCliMode(arrayOf("--purge-deleted")))
        assertFailsWith<ConfigException> { parseCliMode(arrayOf("--migrate-only", "--purge-deleted")) }
        assertFailsWith<ConfigException> { parseCliMode(arrayOf("--unknown-flag")) }
    }

    @Test
    fun databasePoolRespectsConfiguredDbPoolSizeAndMigratesOnce() {
        EmbeddedPostgres.builder().setServerConfig("unix_socket_directories", "/tmp").start().use { pg ->
            val url = "postgresql://postgres:postgres@127.0.0.1:${pg.port}/postgres?sslmode=disable"
            val cfg = ServerConfig.fromEnv(
                mapOf(
                    "DATABASE_URL" to url,
                    "CLERK_ISSUER" to "https://issuer.example",
                    "CLERK_JWKS_URL" to "https://issuer.example/.well-known/jwks.json",
                    "DB_POOL_SIZE" to "4",
                    "MIGRATE_ON_STARTUP" to "false",
                    "INSTANCE_ID" to "node-test-1",
                ),
            )
            Database.createDataSource(cfg).use { ds ->
                assertEquals(4, ds.maximumPoolSize)
                assertEquals(1, ds.minimumIdle)
                Migrations.migrate(ds)
                ds.connection.use { conn ->
                    conn.createStatement().use { st ->
                        st.executeQuery("SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE").use { rs ->
                            assertTrue(rs.next())
                            assertTrue(rs.getInt(1) >= 1)
                        }
                    }
                }
            }
        }
    }
}
