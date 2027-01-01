package com.vabotham.server

import com.vabotham.server.auth.TEST_AUDIENCE
import com.vabotham.server.auth.TEST_AZP
import com.vabotham.server.config.ServerConfig
import com.vabotham.server.db.Database
import com.vabotham.server.db.Migrations
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MigrationIntegrationTest {
    companion object {
        private lateinit var pg: EmbeddedPostgres

        @JvmStatic
        @BeforeAll
        fun startPostgres() {
            pg = EmbeddedPostgres.builder().start()
        }

        @JvmStatic
        @AfterAll
        fun stopPostgres() {
            if (::pg.isInitialized) pg.close()
        }
    }

    private fun createDatabase(prefix: String): String {
        val name = "${prefix}_${System.nanoTime()}".takeLast(50)
        DriverManager.getConnection("jdbc:postgresql://localhost:${pg.port}/postgres", "postgres", "").use { c ->
            c.createStatement().use { st -> st.execute("""CREATE DATABASE "$name"""") }
        }
        return name
    }

    private fun jdbcUrl(db: String): String = "jdbc:postgresql://localhost:${pg.port}/$db"

    private fun configFor(db: String): ServerConfig = ServerConfig.fromEnv(
        mapOf(
            "DATABASE_URL" to "postgresql://postgres@localhost:${pg.port}/$db",
            "CLERK_ISSUER" to "https://issuer.example",
            "CLERK_JWKS_URL" to "https://issuer.example/.well-known/jwks.json",
            "CLERK_AUDIENCE" to TEST_AUDIENCE,
            "CLERK_AZP" to TEST_AZP,
        ),
    )

    private fun historyRows(db: String): List<Triple<String?, String, Boolean>> {
        DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
            c.createStatement().use { st ->
                st.executeQuery(
                    "SELECT version, type, success FROM flyway_schema_history ORDER BY installed_rank",
                ).use { rs ->
                    val rows = mutableListOf<Triple<String?, String, Boolean>>()
                    while (rs.next()) rows.add(Triple(rs.getString(1), rs.getString(2), rs.getBoolean(3)))
                    return rows
                }
            }
        }
    }

    private fun queryStrings(db: String, sql: String): List<String> {
        DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
            c.createStatement().use { st ->
                st.executeQuery(sql).use { rs ->
                    val rows = mutableListOf<String>()
                    while (rs.next()) rows.add(rs.getString(1))
                    return rows
                }
            }
        }
    }

    @Test
    fun freshDatabaseAppliesAllMigrationsAndPoolConfig() {
        val db = createDatabase("fresh")
        Database.createDataSource(configFor(db)).use { ds ->
            assertEquals(8, ds.maximumPoolSize)
            assertEquals("vabotham-pool", ds.poolName)
            assertTrue(ds.jdbcUrl.endsWith("?connectTimeout=10"), "unexpected jdbc url: ${ds.jdbcUrl}")

            Migrations.migrate(ds)
            Migrations.migrate(ds) // idempotent second run

            val history = historyRows(db)
            assertEquals(
                listOf(
                    Triple("1", "SQL", true),
                    Triple("2", "SQL", true),
                    Triple("3", "SQL", true),
                    Triple("4", "SQL", true),
                    Triple("5", "SQL", true),
                    Triple("6", "SQL", true),
                    Triple("7", "SQL", true),
                    Triple("8", "SQL", true),
                    Triple("9", "SQL", true),
                    Triple("10", "SQL", true),
                    Triple("11", "SQL", true),
                    Triple("12", "SQL", true),
                    Triple("13", "SQL", true),
                    Triple("14", "SQL", true),
                    Triple("15", "SQL", true),
                    Triple("16", "SQL", true),
                    Triple("17", "SQL", true),
                    Triple("18", "SQL", true),
                    Triple("19", "SQL", true),
                    Triple("20", "SQL", true),
                    Triple("21", "SQL", true),
                    Triple("22", "SQL", true),
                    Triple("23", "SQL", true),
                ),
                history,
            )

            val tables = queryStrings(
                db,
                "SELECT table_name FROM information_schema.tables " +
                    "WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history' ORDER BY table_name",
            )
            assertEquals(
                listOf("boards", "card_tags", "cards", "checklist_items", "export_requests", "focus_sessions", "lanes", "pending_account_deletions", "reminders", "tags"),
                tables,
            )

            val expectedIndexes = listOf(
                "idx_boards_user_active",
                "idx_lanes_board_pos",
                "idx_cards_lane_pos",
                "idx_cards_user_due_active",
                "idx_cards_board_template",
                "idx_cards_board_archived",
                "idx_checklist_card_pos",
                "idx_tags_board_name_active",
                "idx_card_tags_user",
                "idx_reminders_user_active",
                "idx_reminders_card_active",
                "idx_boards_user_id_active",
                "idx_cards_board_active",
                "idx_cards_lane_all_active",
                "idx_cards_board_archived_id",
                "idx_card_tags_tag_user",
                "idx_reminders_user_effective",
                "idx_lanes_board_rev",
                "idx_cards_board_rev",
                "idx_checklist_card_rev",
                "idx_tags_board_rev",
                "idx_reminders_user_rev",
                "idx_focus_sessions_board_started",
                "idx_focus_sessions_card",
                "idx_export_requests_user_requested",
                "idx_export_requests_requested",
                "idx_boards_deleted_at",
                "idx_lanes_deleted_at",
                "idx_cards_deleted_at",
                "idx_checklist_items_deleted_at",
                "idx_tags_deleted_at",
                "idx_reminders_deleted_at",
                "idx_focus_sessions_deleted_at",
                "idx_pending_account_deletions_work",
                "idx_pending_account_deletions_tombstone_prune",
            )
            val indexes = queryStrings(
                db,
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'public' ORDER BY indexname",
            )
            assertTrue(indexes.containsAll(expectedIndexes), "missing indexes: ${expectedIndexes - indexes.toSet()}")

            DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
                c.createStatement().use { st ->
                    st.execute(
                        """
                        INSERT INTO boards (id, user_id, name, template)
                        VALUES ('11111111-1111-7111-8111-111111111111', 'u1', 'Board', 'blank')
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO lanes (id, user_id, board_id, name, position)
                        VALUES ('22222222-2222-7222-8222-222222222222', 'u1',
                                '11111111-1111-7111-8111-111111111111', 'Todo', 'a')
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO cards (id, user_id, board_id, lane_id, title, position)
                        VALUES ('33333333-3333-7333-8333-333333333333', 'u1',
                                '11111111-1111-7111-8111-111111111111',
                                '22222222-2222-7222-8222-222222222222', 'Card', 'a')
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO reminders (id, user_id, card_id, trigger_at)
                        VALUES ('44444444-4444-7444-8444-444444444444', 'u1',
                                '33333333-3333-7333-8333-333333333333', NOW())
                        """.trimIndent(),
                    )
                }
            }
            assertEquals(
                listOf("false"),
                queryStrings(
                    db,
                    "SELECT is_done::text FROM lanes WHERE id = '22222222-2222-7222-8222-222222222222'",
                ),
            )
            assertEquals(
                listOf("none|0"),
                queryStrings(
                    db,
                    "SELECT repeat_rule || '|' || tz_offset_minutes FROM reminders " +
                        "WHERE id = '44444444-4444-7444-8444-444444444444'",
                ),
            )
        }
    }

    @Test
    fun freshDatabaseStartsNettyAndServesHealth() {
        val db = createDatabase("health")
        val port = ServerSocket(0).use { it.localPort }
        val config = configFor(db).copy(bindHost = "127.0.0.1", bindPort = port)
        Database.createDataSource(config).use { ds ->
            Migrations.migrate(ds)
            val server = embeddedServer(Netty, port = port, host = "127.0.0.1") {
                module(config, ds)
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

    @Test
    fun existingLegacySchemaBaselinesAtV5AndPreservesData() {
        val db = createDatabase("baseline")
        DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
            SchemaFixtures.applyMigrationFiles(c, maxVersion = 5)
            c.createStatement().use { st ->
                st.execute(
                    """
                    INSERT INTO boards (id, user_id, name, template)
                    VALUES ('aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaaa', 'legacy-user', 'Existing board', 'blank')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO lanes (id, user_id, board_id, name, position)
                    VALUES ('bbbbbbbb-bbbb-7bbb-8bbb-bbbbbbbbbbbb', 'legacy-user',
                            'aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaaa', 'Existing lane', 'a')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO cards (id, user_id, board_id, lane_id, title, position)
                    VALUES ('cccccccc-cccc-7ccc-8ccc-cccccccccccc', 'legacy-user',
                            'aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaaa',
                            'bbbbbbbb-bbbb-7bbb-8bbb-bbbbbbbbbbbb', 'Existing card', 'a')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO reminders (id, user_id, card_id, trigger_at, repeat_rule)
                    VALUES ('dddddddd-dddd-7ddd-8ddd-dddddddddddd', 'legacy-user',
                            'cccccccc-cccc-7ccc-8ccc-cccccccccccc', NOW(), 'weekdays')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO reminders (id, user_id, card_id, trigger_at, repeat_rule)
                    VALUES ('eeeeeeee-eeee-7eee-8eee-eeeeeeeeeeee', 'legacy-user',
                            'cccccccc-cccc-7ccc-8ccc-cccccccccccc', NOW(), 'daily')
                    """.trimIndent(),
                )
            }
        }
        assertFalse("flyway_schema_history" in queryStrings(
            db,
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'",
        ))

        Database.createDataSource(configFor(db)).use { ds ->
            Migrations.migrate(ds)
            Migrations.migrate(ds)

            assertEquals(
                listOf(
                    Triple("5", "BASELINE", true),
                    Triple("6", "SQL", true),
                    Triple("7", "SQL", true),
                    Triple("8", "SQL", true),
                    Triple("9", "SQL", true),
                    Triple("10", "SQL", true),
                    Triple("11", "SQL", true),
                    Triple("12", "SQL", true),
                    Triple("13", "SQL", true),
                    Triple("14", "SQL", true),
                    Triple("15", "SQL", true),
                    Triple("16", "SQL", true),
                    Triple("17", "SQL", true),
                    Triple("18", "SQL", true),
                    Triple("19", "SQL", true),
                    Triple("20", "SQL", true),
                    Triple("21", "SQL", true),
                    Triple("22", "SQL", true),
                    Triple("23", "SQL", true),
                ),
                historyRows(db),
            )
            assertEquals(
                listOf("Existing board|Existing lane|false"),
                queryStrings(
                    db,
                    """
                    SELECT b.name || '|' || l.name || '|' || l.is_done::text
                    FROM boards b JOIN lanes l ON l.board_id = b.id
                    WHERE b.user_id = 'legacy-user'
                    """.trimIndent(),
                ),
            )
            assertEquals(
                listOf("color"),
                queryStrings(db, "SELECT prefix_mode FROM boards WHERE user_id = 'legacy-user'"),
            )
            assertEquals(
                listOf("default"),
                queryStrings(db, "SELECT background_preset FROM boards WHERE user_id = 'legacy-user'"),
            )
            assertEquals(
                listOf("1"),
                queryStrings(db, "SELECT count(*)::text FROM boards WHERE user_id = 'legacy-user'"),
            )
            assertEquals(
                listOf("weekly", "daily"),
                queryStrings(
                    db,
                    """
                    SELECT repeat_rule FROM reminders
                    WHERE user_id = 'legacy-user'
                    ORDER BY id ASC
                    """.trimIndent(),
                ),
            )
            assertEquals(
                listOf("1"),
                queryStrings(
                    db,
                    "SELECT count(*)::text FROM pg_constraint WHERE conname = 'reminders_repeat_rule_check'",
                ),
            )
            assertEquals(
                listOf("3|3|1|color"),
                queryStrings(
                    db,
                    """
                    SELECT b.sync_rev || '|' || b.purged_sync_rev || '|' || l.updated_rev || '|' || l.prefix_mode
                    FROM boards b JOIN lanes l ON l.board_id = b.id
                    WHERE b.user_id = 'legacy-user'
                    """.trimIndent(),
                ),
            )
            DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
                c.createStatement().use { st ->
                    st.execute("UPDATE lanes SET name = 'Renamed lane' WHERE user_id = 'legacy-user'")
                }
            }
            assertEquals(
                listOf("4|4|color"),
                queryStrings(
                    db,
                    """
                    SELECT b.sync_rev || '|' || l.updated_rev || '|' || COALESCE(l.prefix_mode, '')
                    FROM boards b JOIN lanes l ON l.board_id = b.id
                    WHERE b.user_id = 'legacy-user'
                    """.trimIndent(),
                ),
            )
        }
    }

    @Test
    fun v17NormalizesLegacyColorPresetsAndBumpsSyncRev() {
        val db = createDatabase("v17_norm")
        val config = configFor(db)
        org.flywaydb.core.Flyway.configure()
            .dataSource(jdbcUrl(db), "postgres", "")
            .locations("classpath:db/migration")
            .target("16")
            .load()
            .migrate()
        DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
            c.createStatement().use { st ->
                st.execute(
                    """
                    INSERT INTO boards (id, user_id, name, template, background_preset)
                    VALUES ('aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaab', 'legacy-bg', 'Old BG', 'blank', 'deep_forest')
                    """.trimIndent(),
                )
            }
        }
        Database.createDataSource(config).use { ds ->
            Migrations.migrate(ds)
            assertEquals(
                listOf("default||3"),
                queryStrings(
                    db,
                    """
                    SELECT background_preset || '|' || description || '|' || sync_rev
                    FROM boards WHERE user_id = 'legacy-bg'
                    """.trimIndent(),
                ),
            )
        }
    }

    @Test
    fun v19NormalizesLegacyWeekdaysAndRejectsUnknownRepeatRule() {
        val db = createDatabase("v19_norm")
        val config = configFor(db)
        org.flywaydb.core.Flyway.configure()
            .dataSource(jdbcUrl(db), "postgres", "")
            .locations("classpath:db/migration")
            .target("18")
            .load()
            .migrate()
        DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
            c.createStatement().use { st ->
                st.execute(
                    """
                    INSERT INTO boards (id, user_id, name, template)
                    VALUES ('aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaac', 'legacy-repeat', 'Legacy Repeat', 'blank')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO lanes (id, user_id, board_id, name, position)
                    VALUES ('bbbbbbbb-bbbb-7bbb-8bbb-bbbbbbbbbbbc', 'legacy-repeat',
                            'aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaac', 'Todo', 'a')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO cards (id, user_id, board_id, lane_id, title, position)
                    VALUES ('cccccccc-cccc-7ccc-8ccc-cccccccccccc', 'legacy-repeat',
                            'aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaac',
                            'bbbbbbbb-bbbb-7bbb-8bbb-bbbbbbbbbbbc', 'Legacy Card', 'a')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO reminders (id, user_id, card_id, trigger_at, repeat_rule)
                    VALUES ('dddddddd-dddd-7ddd-8ddd-dddddddddddd', 'legacy-repeat',
                            'cccccccc-cccc-7ccc-8ccc-cccccccccccc', NOW(), 'weekdays')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO reminders (id, user_id, card_id, trigger_at, repeat_rule)
                    VALUES ('eeeeeeee-eeee-7eee-8eee-eeeeeeeeeeee', 'legacy-repeat',
                            'cccccccc-cccc-7ccc-8ccc-cccccccccccc', NOW(), 'daily')
                    """.trimIndent(),
                )
            }
        }
        Database.createDataSource(config).use { ds ->
            Migrations.migrate(ds)
            assertEquals(
                listOf("weekly", "daily"),
                queryStrings(
                    db,
                    """
                    SELECT repeat_rule FROM reminders
                    WHERE user_id = 'legacy-repeat'
                    ORDER BY id ASC
                    """.trimIndent(),
                ),
            )
            DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
                c.createStatement().use { st ->
                    for (rule in listOf("none", "daily", "weekly", "monthly", "yearly")) {
                        st.execute(
                            "UPDATE reminders SET repeat_rule = '$rule' " +
                                "WHERE id = 'dddddddd-dddd-7ddd-8ddd-dddddddddddd'",
                        )
                    }
                    for (invalidRule in listOf("weekdays", "bogus")) {
                        val error = assertFailsWith<java.sql.SQLException> {
                            st.execute(
                                "UPDATE reminders SET repeat_rule = '$invalidRule' " +
                                    "WHERE id = 'dddddddd-dddd-7ddd-8ddd-dddddddddddd'",
                            )
                        }
                        assertEquals("23514", error.sqlState)
                    }
                }
            }
        }
    }

    @Test
    fun syncRevTriggersStampBoardAndChildRowsAndTombstones() {
        val db = createDatabase("triggers")
        Database.createDataSource(configFor(db)).use { ds ->
            Migrations.migrate(ds)
            DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
                c.createStatement().use { st ->
                    st.execute(
                        """
                        INSERT INTO boards (id, user_id, name, template)
                        VALUES ('11111111-1111-7111-8111-111111111111', 'trig', 'Board', 'blank')
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO lanes (id, user_id, board_id, name, position)
                        VALUES ('22222222-2222-7222-8222-222222222222', 'trig',
                                '11111111-1111-7111-8111-111111111111', 'Todo', 'a')
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO cards (id, user_id, board_id, lane_id, title, position)
                        VALUES ('33333333-3333-7333-8333-333333333333', 'trig',
                                '11111111-1111-7111-8111-111111111111',
                                '22222222-2222-7222-8222-222222222222', 'Card', 'a')
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO checklist_items (id, user_id, card_id, text, position)
                        VALUES ('44444444-4444-7444-8444-444444444444', 'trig',
                                '33333333-3333-7333-8333-333333333333', 'Step', 'a')
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO tags (id, user_id, board_id, name, color)
                        VALUES ('55555555-5555-7555-8555-555555555555', 'trig',
                                '11111111-1111-7111-8111-111111111111', 'tag', '#112233')
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO reminders (id, user_id, card_id, trigger_at)
                        VALUES ('66666666-6666-7666-8666-666666666666', 'trig',
                                '33333333-3333-7333-8333-333333333333', NOW())
                        """.trimIndent(),
                    )
                }
            }
            val before = queryStrings(db, "SELECT sync_rev::text FROM boards WHERE user_id = 'trig'").single().toLong()
            assertTrue(before >= 6L, "expected board sync_rev incremented for children, was $before")
            assertEquals(
                listOf("2|3|4|5|6"),
                queryStrings(
                    db,
                    """
                    SELECT
                      (SELECT updated_rev::text FROM lanes WHERE user_id='trig') || '|' ||
                      (SELECT updated_rev::text FROM cards WHERE user_id='trig') || '|' ||
                      (SELECT updated_rev::text FROM checklist_items WHERE user_id='trig') || '|' ||
                      (SELECT updated_rev::text FROM tags WHERE user_id='trig') || '|' ||
                      (SELECT updated_rev::text FROM reminders WHERE user_id='trig')
                    """.trimIndent(),
                ),
            )
            DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
                c.createStatement().use { st ->
                    st.execute("UPDATE cards SET title = 'Updated' WHERE user_id = 'trig'")
                }
            }
            val afterCard = queryStrings(db, "SELECT sync_rev::text FROM boards WHERE user_id = 'trig'").single().toLong()
            assertEquals(before + 1, afterCard)
            assertEquals(
                afterCard.toString(),
                queryStrings(db, "SELECT updated_rev::text FROM cards WHERE user_id = 'trig'").single(),
            )
            DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
                c.createStatement().use { st ->
                    st.execute("UPDATE checklist_items SET deleted_at = NOW(), updated_at = NOW() WHERE user_id = 'trig'")
                    st.execute("UPDATE lanes SET deleted_at = NOW(), updated_at = NOW() WHERE user_id = 'trig'")
                }
            }
            val afterDelete = queryStrings(db, "SELECT sync_rev::text FROM boards WHERE user_id = 'trig'").single().toLong()
            assertEquals(afterCard + 2, afterDelete)
            assertEquals(
                (afterDelete - 1).toString(),
                queryStrings(db, "SELECT updated_rev::text FROM checklist_items WHERE user_id = 'trig'").single(),
            )
            assertEquals(
                "true|$afterDelete",
                queryStrings(
                    db,
                    "SELECT (deleted_at IS NOT NULL)::text || '|' || updated_rev::text FROM lanes WHERE user_id = 'trig'",
                ).single(),
            )
        }
    }

    @Test
    fun freshFlywaySchemaMatchesManuallyAppliedMigrations() {
        val legacyDb = createDatabase("legacy_schema")
        val freshDb = createDatabase("fresh_schema")
        DriverManager.getConnection(jdbcUrl(legacyDb), "postgres", "").use { c ->
            SchemaFixtures.applyMigrationFiles(c)
        }
        Database.createDataSource(configFor(freshDb)).use { ds ->
            Migrations.migrate(ds)
        }
        assertEquals(schemaSnapshot(legacyDb), schemaSnapshot(freshDb))
    }

    private fun schemaSnapshot(db: String): List<String> {
        DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c: Connection ->
            val snapshot = mutableListOf<String>()
            c.createStatement().use { st ->
                st.executeQuery(
                    """
                    SELECT table_name, column_name, data_type, udt_name,
                           is_nullable, COALESCE(column_default, '<null>'),
                           COALESCE(collation_name, '<null>'),
                           COALESCE(character_maximum_length::text, '<null>')
                    FROM information_schema.columns
                    WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
                    ORDER BY table_name, column_name
                    """.trimIndent(),
                ).use { rs: ResultSet ->
                    while (rs.next()) {
                        // Column order is not part of the wire contract; compare named columns only.
                        snapshot.add("COL|" + (1..8).joinToString("|") { rs.getString(it) ?: "<null>" })
                    }
                }
                st.executeQuery(
                    """
                    SELECT tablename, indexname, indexdef
                    FROM pg_indexes
                    WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
                    ORDER BY tablename, indexname
                    """.trimIndent(),
                ).use { rs: ResultSet ->
                    while (rs.next()) {
                        snapshot.add("IDX|${rs.getString(1)}|${rs.getString(2)}|${rs.getString(3)}")
                    }
                }
                st.executeQuery(
                    """
                    SELECT c.relname, con.contype, pg_get_constraintdef(con.oid)
                    FROM pg_constraint con
                    JOIN pg_class c ON c.oid = con.conrelid
                    JOIN pg_namespace n ON n.oid = c.relnamespace
                    WHERE n.nspname = 'public' AND c.relname <> 'flyway_schema_history'
                    ORDER BY c.relname, con.contype, pg_get_constraintdef(con.oid)
                    """.trimIndent(),
                ).use { rs: ResultSet ->
                    while (rs.next()) {
                        snapshot.add("CON|${rs.getString(1)}|${rs.getString(2)}|${rs.getString(3)}")
                    }
                }
            }
            return snapshot
        }
    }
    @Test
    fun v23BackfillsMissingCompletedAtOnDoneLaneCards() {
        val db = createDatabase("v23_backfill")
        val config = configFor(db)
        org.flywaydb.core.Flyway.configure()
            .dataSource(jdbcUrl(db), "postgres", "")
            .locations("classpath:db/migration")
            .target("22")
            .load()
            .migrate()
        DriverManager.getConnection(jdbcUrl(db), "postgres", "").use { c ->
            c.createStatement().use { st ->
                st.execute(
                    """
                    INSERT INTO boards (id, user_id, name, template)
                    VALUES ('aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaad', 'legacy-completed', 'Legacy Completed', 'blank')
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO lanes (id, user_id, board_id, name, position, is_done)
                    VALUES ('bbbbbbbb-bbbb-7bbb-8bbb-bbbbbbbbbbbd', 'legacy-completed',
                            'aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaad', 'Done', 'a', TRUE)
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO cards (id, user_id, board_id, lane_id, title, position, completed_at)
                    VALUES ('cccccccc-cccc-7ccc-8ccc-cccccccccccd', 'legacy-completed',
                            'aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaad',
                            'bbbbbbbb-bbbb-7bbb-8bbb-bbbbbbbbbbbd',
                            'Imported Done', 'a', NULL)
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO boards (id, user_id, name, template, deleted_at)
                    VALUES ('aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaae', 'legacy-completed',
                            'Deleted Done Board', 'blank', NOW())
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO lanes (id, user_id, board_id, name, position, is_done, deleted_at)
                    VALUES ('bbbbbbbb-bbbb-7bbb-8bbb-bbbbbbbbbbbe', 'legacy-completed',
                            'aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaae', 'Done', 'a', TRUE, NOW())
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO cards (id, user_id, board_id, lane_id, title, position, completed_at, deleted_at)
                    VALUES ('cccccccc-cccc-7ccc-8ccc-ccccccccccce', 'legacy-completed',
                            'aaaaaaaa-aaaa-7aaa-8aaa-aaaaaaaaaaae',
                            'bbbbbbbb-bbbb-7bbb-8bbb-bbbbbbbbbbbe',
                            'Deleted Done', 'a', NULL, NOW())
                    """.trimIndent(),
                )
            }
        }
        Database.createDataSource(config).use { ds ->
            Migrations.migrate(ds)
            assertEquals(
                listOf("true", "true"),
                queryStrings(
                    db,
                    "SELECT (completed_at IS NOT NULL)::text FROM cards " +
                        "WHERE id IN ('cccccccc-cccc-7ccc-8ccc-cccccccccccd', 'cccccccc-cccc-7ccc-8ccc-ccccccccccce') " +
                        "ORDER BY id",
                ),
            )
        }
    }

}
