package com.vabotham.server.db

import com.vabotham.core.UtcTime
import com.vabotham.server.routes.execute
import com.vabotham.server.routes.lockAccountLifecycle
import com.vabotham.server.routes.query
import com.vabotham.server.routes.str
import com.vabotham.server.routes.textArray
import com.vabotham.server.routes.uuidArray
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.sql.DataSource

data class PurgeSummary(
    val lockAcquired: Boolean,
    val retentionDays: Int,
    val cutoffUtc: String,
    val focusSessions: Int = 0,
    val reminders: Int = 0,
    val checklistItems: Int = 0,
    val cards: Int = 0,
    val tags: Int = 0,
    val lanes: Int = 0,
    val boards: Int = 0,
    val exportRequests: Int = 0,
) {
    val totalDeleted: Int
        get() = focusSessions + reminders + checklistItems + cards + tags + lanes + boards + exportRequests
}

/**
 * Single-runner weekly purge for expired soft-deleted entities (`deleted_at < cutoff`) and stale
 * `export_requests` rows (`requested_at < cutoff`). Guarded by a Postgres session advisory lock
 * so concurrent runners skip cleanly without blocking, and executes dependency-safe bounded batches
 * in short transactions to avoid long locks or table bloat.
 */
class SoftDeletePurgeService(
    private val dataSource: DataSource,
    private val nowProvider: () -> Instant = { Instant.now() },
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val accountDeletionService: AccountDeletionService? = AccountDeletionService(
        dataSource = dataSource,
        nowProvider = nowProvider,
    ),
) {
    private val log = LoggerFactory.getLogger(SoftDeletePurgeService::class.java)

    init {
        require(batchSize >= 1) { "batchSize must be >= 1" }
    }

    fun purgeExpired(retentionDays: Int): PurgeSummary {
        require(retentionDays >= 1) { "retentionDays must be >= 1" }
        val cutoff = nowProvider().minus(retentionDays.toLong(), ChronoUnit.DAYS)
        val cutoffIso = UtcTime.formatUtcIsoEpoch(cutoff.epochSecond)

        val summary = dataSource.connection.use { lockConn ->
            val acquired = lockConn.prepareStatement("SELECT pg_try_advisory_lock(?)").use { stmt ->
                stmt.setLong(1, ADVISORY_LOCK_ID)
                stmt.executeQuery().use { rs ->
                    rs.next() && rs.getBoolean(1)
                }
            }
            if (!acquired) {
                log.info("Soft-delete purge skipped because another runner holds advisory lock (cutoff={})", cutoffIso)
                return PurgeSummary(lockAcquired = false, retentionDays = retentionDays, cutoffUtc = cutoffIso)
            }
            try {
                val exportRequests = purgeTableBatched(lockConn, "export_requests", "requested_at", cutoffIso, batchSize, requiresNotNull = false)
                val focusSessions = purgeTableBatched(lockConn, "focus_sessions", "deleted_at", cutoffIso, batchSize, requiresNotNull = true)
                val reminders = purgeTableBatched(lockConn, "reminders", "deleted_at", cutoffIso, batchSize, requiresNotNull = true)
                val checklistItems = purgeTableBatched(lockConn, "checklist_items", "deleted_at", cutoffIso, batchSize, requiresNotNull = true)
                val cards = purgeTableBatched(lockConn, "cards", "deleted_at", cutoffIso, batchSize, requiresNotNull = true)
                val tags = purgeTableBatched(lockConn, "tags", "deleted_at", cutoffIso, batchSize, requiresNotNull = true)
                val lanes = purgeTableBatched(lockConn, "lanes", "deleted_at", cutoffIso, batchSize, requiresNotNull = true)
                val boards = purgeTableBatched(lockConn, "boards", "deleted_at", cutoffIso, minOf(batchSize, MAX_BOARD_BATCH), requiresNotNull = true)

                PurgeSummary(
                    lockAcquired = true,
                    retentionDays = retentionDays,
                    cutoffUtc = cutoffIso,
                    focusSessions = focusSessions,
                    reminders = reminders,
                    checklistItems = checklistItems,
                    cards = cards,
                    tags = tags,
                    lanes = lanes,
                    boards = boards,
                    exportRequests = exportRequests,
                ).also {
                    log.info(
                        "Soft-delete purge completed retentionDays={} cutoff={} total={} boards={} lanes={} tags={} cards={} checklists={} reminders={} focus={} exports={}",
                        retentionDays,
                        cutoffIso,
                        it.totalDeleted,
                        boards,
                        lanes,
                        tags,
                        cards,
                        checklistItems,
                        reminders,
                        focusSessions,
                        exportRequests,
                    )
                }
            } finally {
                try {
                    lockConn.prepareStatement("SELECT pg_advisory_unlock(?)").use { stmt ->
                        stmt.setLong(1, ADVISORY_LOCK_ID)
                        stmt.executeQuery().close()
                    }
                } catch (_: Throwable) {
                    // Lock also releases automatically when lockConn closes.
                }
            }
        }
        // Run after releasing lockConn so DB_POOL_SIZE=1 never needs two simultaneous connections.
        accountDeletionService?.sweepPendingDeletionsBlocking()
        return summary
    }

    private fun purgeTableBatched(
        conn: Connection,
        table: String,
        timestampCol: String,
        cutoffIso: String,
        tableBatchSize: Int,
        requiresNotNull: Boolean,
    ): Int {
        val predicate = if (requiresNotNull) {
            "$timestampCol IS NOT NULL AND $timestampCol < \$1::timestamptz"
        } else {
            "$timestampCol < \$1::timestamptz"
        }
        val targetPredicate = if (requiresNotNull) {
            "t.$timestampCol IS NOT NULL AND t.$timestampCol < \$2::timestamptz"
        } else {
            "t.$timestampCol < \$2::timestamptz"
        }
        val sql = "DELETE FROM $table t WHERE t.id = ANY(\$1::uuid[]) AND $targetPredicate"
        var total = 0
        while (true) {
            val deleted = tx(conn) {
                val candidateUsers = conn.query(
                    "SELECT DISTINCT user_id FROM (" +
                        "SELECT user_id FROM $table WHERE $predicate ORDER BY $timestampCol ASC, id ASC LIMIT $tableBatchSize" +
                        ") candidates ORDER BY user_id",
                    cutoffIso,
                ).map { it.str("user_id") }
                if (candidateUsers.isEmpty()) return@tx 0
                for (uid in candidateUsers) conn.lockAccountLifecycle(uid)
                val victimIds = conn.query(
                    "SELECT id::text AS id FROM $table WHERE $predicate AND user_id = ANY(\$2::text[]) " +
                        "ORDER BY $timestampCol ASC, id ASC LIMIT $tableBatchSize FOR UPDATE",
                    cutoffIso,
                    conn.textArray(candidateUsers),
                ).map { it.str("id") }
                if (victimIds.isEmpty()) return@tx 0
                conn.execute(sql, conn.uuidArray(victimIds), cutoffIso)
            }
            total += deleted
            if (deleted == 0) break
        }
        return total
    }

    private fun <T> tx(conn: Connection, block: () -> T): T {
        val prevAuto = conn.autoCommit
        conn.autoCommit = false
        return try {
            val result = block()
            conn.commit()
            result
        } catch (t: Throwable) {
            try { conn.rollback() } catch (_: Throwable) {}
            throw t
        } finally {
            try { conn.autoCommit = prevAuto } catch (_: Throwable) {}
        }
    }

    companion object {
        const val ADVISORY_LOCK_ID = 0x5641424F50555247L
        const val DEFAULT_BATCH_SIZE = 500
        private const val MAX_BOARD_BATCH = 50
    }
}
