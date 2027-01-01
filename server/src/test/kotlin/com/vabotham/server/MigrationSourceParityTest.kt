package com.vabotham.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MigrationSourceParityTest {
    @Test
    fun flywayFilesHaveExpectedVersionsAndOrder() {
        val files = SchemaFixtures.migrationFiles()
        assertEquals(
            listOf(
                "V1__init.sql",
                "V2__reminders.sql",
                "V3__reminder_repeat.sql",
                "V4__perf_indexes.sql",
                "V5__lane_is_done.sql",
                "V6__sync_rev.sql",
                "V7__lane_prefix_icons.sql",
                "V8__focus_sessions.sql",
                "V9__board_prefix.sql",
                "V10__agenda_index.sql",
                "V11__card_templates.sql",
                "V12__board_background.sql",
                "V13__focus_global_index.sql",
                "V14__card_completed_at.sql",
                "V15__drop_duplicate_boards_index.sql",
                "V16__export_requests.sql",
                "V17__board_description_and_patterns.sql",
                "V18__reminder_repeat_anchor.sql",
                "V19__normalize_legacy_reminder_repeat.sql",
                "V20__focus_sessions_preserve_on_purge.sql",
                "V21__purge_sync_watermark_and_indexes.sql",
                "V22__pending_account_deletions.sql",
                "V23__backfill_done_lane_completed_at.sql",
            ),
            files.map { it.first },
        )
    }

    @Test
    fun flywayMigrationSqlContainsCoreSchemaObjects() {
        val root = SchemaFixtures.findRepoRoot()
        val statements = SchemaFixtures.allMigrationStatements(root)
        assertEquals(STATEMENT_COUNT, statements.size)
        val joined = statements.joinToString("\n")
        for (table in listOf(
            "boards",
            "lanes",
            "cards",
            "checklist_items",
            "tags",
            "card_tags",
            "reminders",
            "focus_sessions",
            "export_requests",
            "pending_account_deletions",
        )) {
            assertTrue(
                statements.any { it.startsWith("CREATE TABLE IF NOT EXISTS $table") },
                "Missing CREATE TABLE for $table in migrations:\n$joined",
            )
        }
        assertTrue(statements.any { it.startsWith("ALTER TABLE reminders") })
        assertTrue(statements.any { it.startsWith("UPDATE cards c") && it.contains("completed_at") })
        assertTrue(joined.contains("is_done"))
        assertTrue(joined.contains("sync_rev"))
        assertTrue(joined.contains("prefix_mode"))
        assertTrue(joined.contains("focus_sessions"))
        assertTrue(joined.contains("icon_kind"))
        assertTrue(joined.contains("idx_cards_user_due_active"))
        assertTrue(joined.contains("is_template"))
        assertTrue(joined.contains("idx_cards_board_template"))
        assertTrue(joined.contains("background_preset"))
        assertTrue(joined.contains("idx_focus_sessions_user_started"))
        assertTrue(joined.contains("idx_focus_sessions_user_id_desc"))
        assertTrue(joined.contains("completed_at"))
        assertTrue(joined.contains("idx_cards_user_completed_at"))
        assertTrue(statements.any { it == "DROP INDEX IF EXISTS idx_boards_user_sync" })
        assertTrue(joined.contains("idx_export_requests_user_requested"))
        assertTrue(joined.contains("idx_export_requests_requested"))
        assertTrue(joined.contains("description"))
        assertTrue(joined.contains("repeat_anchor_day"))
        assertTrue(joined.contains("reminders_repeat_rule_check"))
        assertTrue(joined.contains("weekdays"))
        assertTrue(joined.contains("card_title_snapshot"))
        assertTrue(joined.contains("ON DELETE SET NULL"))
        assertTrue(joined.contains("knt_snapshot_focus_card_title"))
        assertTrue(joined.contains("purged_sync_rev"))
        assertTrue(joined.contains("WHERE deleted_at IS NOT NULL"))
        assertTrue(joined.contains("idx_cards_deleted_at"))
        assertTrue(joined.contains("pending_account_deletions"))
        assertTrue(joined.contains("idx_pending_account_deletions_work"))
        assertTrue(joined.contains("idx_pending_account_deletions_tombstone_prune"))
    }

    private companion object {
        const val STATEMENT_COUNT = 102
    }
}
