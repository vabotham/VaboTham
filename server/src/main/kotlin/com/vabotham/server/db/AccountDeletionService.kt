package com.vabotham.server.db

import com.vabotham.core.UtcTime
import com.vabotham.server.auth.ClerkAccountDeleter
import com.vabotham.server.auth.ClerkDeleteResult
import com.vabotham.server.auth.ClerkUserStatus
import com.vabotham.server.auth.JwtVerifier
import com.vabotham.server.events.UserStreamCloser
import com.vabotham.server.observability.AlertDispatcher
import com.vabotham.server.observability.hashedUserRef
import com.vabotham.server.routes.Db
import com.vabotham.server.routes.bool
import com.vabotham.server.routes.execute
import com.vabotham.server.routes.lockAccountLifecycle
import com.vabotham.server.routes.long
import com.vabotham.server.routes.query
import com.vabotham.server.routes.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

sealed interface AccountDeleteOutcome {
    data object Unconfigured : AccountDeleteOutcome
    data class ClerkFailed(val reason: String) : AccountDeleteOutcome
    data class Deleted(val counts: Map<String, Int>) : AccountDeleteOutcome
    data object DbWipePending : AccountDeleteOutcome
}

data class AccountDeletionSweepSummary(
    val lockAcquired: Boolean,
    val dbWiped: Int = 0,
    val staleReconciledDeleted: Int = 0,
    val staleReconciledAborted: Int = 0,
    val staleFailed: Int = 0,
    val tombstonesPruned: Int = 0,
    val phase1LockContended: Boolean = false,
    val phase3LockContended: Boolean = false,
)

/**
 * Clerk-first durable saga + outbox for `DELETE /me`.
 *
 * Flow:
 * 1. Record durable deletion intent (`clerk_deleted = FALSE`, bumped `intent_version` and
 *    `active_count`) before calling Clerk.
 * 2. Delete Clerk user first (with bounded retries).
 *    - If DELETE returns an ambiguous failure (`429`/`5xx`/transport), immediately probe
 *      `checkUserStatus` (`GET /v1/users/{id}`):
 *      - `Missing` (`404`): Clerk did delete the user -> proceed as Clerk deleted.
 *      - `Exists`: decrement `active_count` and delete the intent only when `active_count == 0`,
 *        then return `502`.
 *      - `Failed` (still ambiguous): keep the intent row (`active_count` decremented) so stale
 *        reconciliation resolves it once Clerk recovers, and return `502`.
 * 3. Once Clerk deletion is confirmed:
 *    - Record an in-process revocation guard and close open SSE streams immediately, then retry
 *      `markClerkDeleted()` inside `NonCancellable` so cached JWTs are rejected immediately across
 *      DB blips or client disconnects; subsequent `isUserDeletionBlocked` / sweep heals Postgres if
 *      DB had dropped.
 *    - Atomically wipe all 9 Postgres tables + mark `db_deleted`.
 * 4. Background & `--purge-deleted` outbox sweep runs each DB step in a short transaction with a
 *    transaction-scoped `pg_try_advisory_xact_lock` (so the pool is never held across batches),
 *    keeps all network I/O (`UserStreamCloser` + `checkUserStatus`) outside DB connections/locks,
 *    preserves tombstones for `MAX_TOKEN_TTL_SECS + 2 * CLOCK_LEEWAY_SECS` (`86_420s`) to outlive
 *    any accepted Clerk session or Desktop OAuth token (including expiry leeway), and exposes
 *    lock contention cleanly.
 */
class AccountDeletionService(
    private val dataSource: DataSource,
    private val clerkDeleter: ClerkAccountDeleter? = null,
    private val alerts: AlertDispatcher? = null,
    private val streamCloser: UserStreamCloser? = null,
    private val nowProvider: () -> Instant = { Instant.now() },
    private val staleIntentGraceSeconds: Long = DEFAULT_STALE_INTENT_GRACE_SECONDS,
    private val tombstoneRetentionSeconds: Long = DEFAULT_TOMBSTONE_RETENTION_SECONDS,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val staleCheckBatchSize: Int = DEFAULT_STALE_CHECK_BATCH_SIZE,
    private val beforeMarkClerkDeleted: (suspend () -> Unit)? = null,
    private val beforeDbWipe: (suspend () -> Unit)? = null,
) {
    private val db = Db(dataSource)
    private val log = LoggerFactory.getLogger(AccountDeletionService::class.java)
    private val recentlyRevokedUsers = ConcurrentHashMap<String, LocalRevocation>()

    suspend fun isUserDeletionBlocked(userId: String): Boolean {
        val nowMs = nowProvider().toEpochMilli()
        val windowMs = tombstoneRetentionSeconds * 1_000L
        val entry = recentlyRevokedUsers[userId]
        if (entry != null) {
            if (nowMs - entry.revokedAtMs <= windowMs) {
                if (!entry.dbMarked) {
                    // Best-effort heal Postgres if a transient DB blip prevented markClerkDeleted earlier.
                    if (healLocalRevocationInDb(userId)) {
                        recentlyRevokedUsers.replace(userId, entry, entry.copy(dbMarked = true))
                    }
                }
                return true
            }
            recentlyRevokedUsers.remove(userId, entry)
        }
        val dbBlocked = db.read { conn ->
            conn.query(
                "SELECT 1 FROM pending_account_deletions WHERE user_id = \$1 AND clerk_deleted = TRUE",
                userId,
            ).isNotEmpty()
        }
        return dbBlocked
    }

    suspend fun deleteAccount(userId: String): AccountDeleteOutcome {
        val ref = hashedUserRef(userId) ?: "unknown"
        val deleter = clerkDeleter ?: run {
            log.error("account_delete_unconfigured ref={}", ref)
            return AccountDeleteOutcome.Unconfigured
        }

        // Step 1: Persist durable deletion intent with CAS version + active caller refcount.
        val preState = db.tx { conn ->
            val rows = conn.query(
                """
                INSERT INTO pending_account_deletions (user_id, requested_at, intent_version, active_count, updated_at)
                VALUES ($1, NOW(), 1, 1, NOW())
                ON CONFLICT (user_id) DO UPDATE
                    SET requested_at = CASE
                            WHEN pending_account_deletions.clerk_deleted THEN pending_account_deletions.requested_at
                            ELSE NOW()
                        END,
                        intent_version = CASE
                            WHEN pending_account_deletions.clerk_deleted THEN pending_account_deletions.intent_version
                            ELSE pending_account_deletions.intent_version + 1
                        END,
                        active_count = CASE
                            WHEN pending_account_deletions.clerk_deleted THEN pending_account_deletions.active_count
                            ELSE pending_account_deletions.active_count + 1
                        END,
                        updated_at = NOW()
                RETURNING clerk_deleted, db_deleted
                """.trimIndent(),
                userId,
            )
            val row = rows.single()
            row.bool("clerk_deleted") to row.bool("db_deleted")
        }

        val (alreadyClerkDeleted, alreadyDbDeleted) = preState
        if (alreadyClerkDeleted && alreadyDbDeleted) {
            return AccountDeleteOutcome.Deleted(ZERO_COUNTS)
        }

        if (!alreadyClerkDeleted) {
            // Step 2 & 3a: Delete Clerk login first inside NonCancellable post-confirm transition.
            var resolvedFailure: ClerkDeleteResult.Failed? = null
            var confirmedExistsInClerk = false
            var clerkMarked = false

            withContext(Dispatchers.IO + NonCancellable) {
                val deleteAttempt = deleter.deleteUser(userId)
                var wasInterrupted = Thread.interrupted()

                val clerkDeletedConfirmed = when (deleteAttempt) {
                    ClerkDeleteResult.Deleted -> true
                    is ClerkDeleteResult.Failed -> {
                        if (wasInterrupted) {
                            resolvedFailure = deleteAttempt
                            false
                        } else {
                            // Probe Clerk before clearing intent so ambiguous 5xx/timeouts cannot erase recovery state.
                            when (val probe = deleter.checkUserStatus(userId)) {
                                ClerkUserStatus.Missing -> true
                                ClerkUserStatus.Exists -> {
                                    confirmedExistsInClerk = true
                                    resolvedFailure = deleteAttempt
                                    false
                                }
                                is ClerkUserStatus.Failed -> {
                                    resolvedFailure = deleteAttempt
                                    false
                                }
                            }
                        }
                    }
                }
                if (Thread.interrupted()) wasInterrupted = true

                if (clerkDeletedConfirmed) {
                    recordLocalRevocation(userId, dbMarked = false)
                    closeStreamsSafely(userId, ref)
                    var lastMarkError: Throwable? = null
                    for (attempt in 1..MARK_CLERK_MAX_ATTEMPTS) {
                        try {
                            beforeMarkClerkDeleted?.invoke()
                            inConnectionTx { conn -> markClerkDeleted(conn, userId) }
                            clerkMarked = true
                            recordLocalRevocation(userId, dbMarked = true)
                            lastMarkError = null
                            break
                        } catch (e: Throwable) {
                            lastMarkError = e
                            if (attempt < MARK_CLERK_MAX_ATTEMPTS) {
                                delay(MARK_CLERK_RETRY_DELAY_MS * attempt)
                            }
                        }
                    }
                    if (!clerkMarked && lastMarkError != null) {
                        log.error("account_delete_mark_clerk_failed ref={}", ref, lastMarkError)
                        alerts?.alert(
                            fingerprint = "account_delete_outbox_write_failed",
                            message = "Failed to mark clerk_deleted=true after Clerk delete: ${lastMarkError.javaClass.simpleName}",
                            severity = "error",
                            userRef = ref,
                        )
                    }
                } else {
                    try {
                        inConnectionTx { conn ->
                            finalizeFailedAttempt(
                                conn = conn,
                                userId = userId,
                                confirmedExists = confirmedExistsInClerk && !wasInterrupted,
                                reason = resolvedFailure?.reason ?: "interrupted",
                            )
                        }
                    } catch (cleanupErr: Throwable) {
                        log.warn("account_delete_intent_cleanup_failed ref={}", ref, cleanupErr)
                    }
                    if (wasInterrupted) {
                        throw CancellationException("Clerk delete interrupted")
                    }
                }
            }
            currentCoroutineContext().ensureActive()

            val failure = resolvedFailure
            if (failure != null) {
                log.warn(
                    "account_delete_clerk_failed ref={} reason={} confirmed_exists={}",
                    ref,
                    failure.reason,
                    confirmedExistsInClerk,
                )
                alerts?.alert(
                    fingerprint = "clerk_user_delete_failed",
                    message = "Clerk delete failed reason=${failure.reason}",
                    severity = "error",
                    userRef = ref,
                )
                return AccountDeleteOutcome.ClerkFailed(failure.reason)
            }

            if (!clerkMarked) {
                return AccountDeleteOutcome.DbWipePending
            }
        } else {
            recordLocalRevocation(userId, dbMarked = true)
            closeStreamsSafely(userId, ref)
        }

        // Step 3b: Wipe all 9 Postgres tables + mark outbox db_deleted=TRUE atomically.
        return try {
            beforeDbWipe?.invoke()
            val counts = db.tx { conn ->
                wipeUserTablesAndCompleteOutbox(conn, userId)
            }
            log.info(
                "account_hard_deleted ref={} clerk_deleted=true boards={} lanes={} cards={} reminders={} focus_sessions={}",
                ref, counts["boards"], counts["lanes"], counts["cards"], counts["reminders"], counts["focus_sessions"],
            )
            AccountDeleteOutcome.Deleted(counts)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log.error("account_delete_db_wipe_failed ref={} reason={}", ref, e.javaClass.simpleName, e)
            recordErrorSafely(userId, e.javaClass.simpleName)
            alerts?.alert(
                fingerprint = "account_delete_db_wipe_failed",
                message = "Postgres wipe failed after Clerk delete: ${e.javaClass.simpleName}",
                severity = "error",
                userRef = ref,
            )
            AccountDeleteOutcome.DbWipePending
        }
    }

    /**
     * Advisory-locked outbox drain for incomplete DB wipes, crashed pre-Clerk intents, and
     * expired cached-JWT revocation tombstones. All external HTTP (`checkUserStatus`) and Valkey
     * Pub/Sub (`closeUser`) I/O executes outside DB connections/locks so `DB_POOL_SIZE=1` and
     * request pools never block on external network calls.
     */
    suspend fun sweepPendingDeletions(): AccountDeletionSweepSummary = withContext(Dispatchers.IO) {
        val now = nowProvider()
        evictExpiredLocalRevocations(now.toEpochMilli())

        val staleIntentCutoffIso = UtcTime.formatUtcIsoEpoch(now.minusSeconds(staleIntentGraceSeconds).epochSecond)
        val pruneCutoffIso = UtcTime.formatUtcIsoEpoch(now.minusSeconds(tombstoneRetentionSeconds).epochSecond)

        var dbWiped = 0
        var staleReconciledDeleted = 0
        var staleReconciledAborted = 0
        var staleFailed = 0
        var tombstonesPruned = 0
        var phase1LockContended = false
        var phase3LockContended = false
        val usersToCloseStreams = ArrayList<String>()
        var staleIntents: List<Pair<String, Long>> = emptyList()

        // Phase 1 (short DB transactions under a transaction-scoped outbox advisory lock):
        // heal pending local revocations, drain DB wipes, prune tombstones, snapshot stale intents.
        if (outboxTx { 1 } == null) {
            return@withContext AccountDeletionSweepSummary(lockAcquired = false)
        }

        for ((revokedUid, entry) in recentlyRevokedUsers) {
            if (entry.dbMarked) continue
            currentCoroutineContext().ensureActive()
            try {
                val healed = outboxTx { conn ->
                    val needsMark = conn.query(
                        "SELECT 1 FROM pending_account_deletions WHERE user_id = \$1 AND clerk_deleted = TRUE",
                        revokedUid,
                    ).isEmpty()
                    if (needsMark) {
                        markClerkDeleted(conn, revokedUid)
                    }
                    true
                }
                if (healed == null) {
                    phase1LockContended = true
                } else {
                    recentlyRevokedUsers.replace(revokedUid, entry, entry.copy(dbMarked = true))
                }
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
            }
        }

        val pendingWipeUsers = db.read { conn ->
            conn.query(
                """
                SELECT user_id FROM pending_account_deletions
                WHERE clerk_deleted = TRUE AND db_deleted = FALSE
                ORDER BY requested_at ASC
                LIMIT $batchSize
                """.trimIndent(),
            ).map { it.str("user_id") }
        }

        for (uid in pendingWipeUsers) {
            currentCoroutineContext().ensureActive()
            val ref = hashedUserRef(uid) ?: "unknown"
            try {
                val wiped = outboxTx { conn -> wipeUserTablesAndCompleteOutbox(conn, uid) }
                if (wiped == null) {
                    phase1LockContended = true
                    continue
                }
                dbWiped++
                usersToCloseStreams.add(uid)
                log.info("account_delete_outbox_wiped ref={}", ref)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                log.error("account_delete_outbox_wipe_failed ref={} reason={}", ref, e.javaClass.simpleName, e)
                staleFailed++
                try {
                    outboxTx { conn -> recordError(conn, uid, e.javaClass.simpleName) }
                } catch (re: Throwable) {
                    if (re is CancellationException) throw re
                }
                alerts?.alert(
                    fingerprint = "account_delete_db_wipe_failed",
                    message = "Outbox DB wipe failed: ${e.javaClass.simpleName}",
                    severity = "error",
                    userRef = ref,
                )
            }
        }

        val pruned = outboxTx { conn ->
            conn.execute(
                """
                WITH doomed AS (
                    SELECT user_id FROM pending_account_deletions
                    WHERE clerk_deleted = TRUE
                      AND db_deleted = TRUE
                      AND media_deleted = TRUE
                      AND db_deleted_at IS NOT NULL
                      AND db_deleted_at < $1::timestamptz
                    LIMIT $batchSize
                )
                DELETE FROM pending_account_deletions p
                USING doomed d
                WHERE p.user_id = d.user_id
                """.trimIndent(),
                pruneCutoffIso,
            )
        }
        if (pruned == null) {
            phase1LockContended = true
        } else {
            tombstonesPruned = pruned
        }

        staleIntents = db.read { conn ->
            conn.query(
                """
                SELECT user_id, intent_version FROM pending_account_deletions
                WHERE clerk_deleted = FALSE AND requested_at < $1::timestamptz
                ORDER BY requested_at ASC
                LIMIT $staleCheckBatchSize
                """.trimIndent(),
                staleIntentCutoffIso,
            ).map { it.str("user_id") to it.long("intent_version") }
        }

        // Phase 1b (No DB connection/lock held): close Valkey/local SSE streams for wiped users.
        for (uid in usersToCloseStreams) {
            currentCoroutineContext().ensureActive()
            closeStreamsSafely(uid, hashedUserRef(uid) ?: "unknown")
        }

        // Phase 2 (No DB connection/lock held): check external Clerk user status for stale intents.
        val reconciledCloseUsers = ArrayList<String>()
        if (staleIntents.isNotEmpty()) {
            val deleter = clerkDeleter
            if (deleter == null) {
                log.warn(
                    "account_delete_stale_intents_unreconciled count={} (CLERK_SECRET_KEY unset)",
                    staleIntents.size,
                )
                staleFailed += staleIntents.size
            } else {
                val checkedStatuses = ArrayList<Triple<String, Long, ClerkUserStatus>>(staleIntents.size)
                for ((uid, ver) in staleIntents) {
                    currentCoroutineContext().ensureActive()
                    val status = deleter.checkUserStatus(uid)
                    if (Thread.interrupted()) {
                        throw CancellationException("Outbox stale user lookup interrupted")
                    }
                    checkedStatuses.add(Triple(uid, ver, status))
                }

                // Phase 3 (short DB transactions under a transaction-scoped outbox advisory lock):
                // apply stale reconciliation with CAS checks.
                if (checkedStatuses.isNotEmpty()) {
                    var phase3LockSkipped = 0
                    for ((uid, observedVer, status) in checkedStatuses) {
                        currentCoroutineContext().ensureActive()
                        val ref = hashedUserRef(uid) ?: "unknown"
                        when (status) {
                            ClerkUserStatus.Missing -> {
                                recordLocalRevocation(uid, dbMarked = false)
                                try {
                                    val marked = outboxTx { conn ->
                                        val stillNeedsWipe = conn.query(
                                            "SELECT db_deleted FROM pending_account_deletions WHERE user_id = \$1",
                                            uid,
                                        ).firstOrNull()?.let { !it.bool("db_deleted") } ?: false
                                        if (!stillNeedsWipe) return@outboxTx false
                                        markClerkDeleted(conn, uid)
                                        true
                                    }
                                    when (marked) {
                                        null -> {
                                            phase3LockContended = true
                                            phase3LockSkipped++
                                        }
                                        false -> Unit
                                        true -> {
                                            recordLocalRevocation(uid, dbMarked = true)
                                            reconciledCloseUsers.add(uid)
                                            val wiped = outboxTx { conn ->
                                                val alreadyDeleted = conn.query(
                                                    "SELECT db_deleted FROM pending_account_deletions WHERE user_id = \$1",
                                                    uid,
                                                ).firstOrNull()?.bool("db_deleted") ?: true
                                                if (alreadyDeleted) return@outboxTx false
                                                wipeUserTablesAndCompleteOutbox(conn, uid)
                                                true
                                            }
                                            when (wiped) {
                                                null -> {
                                                    phase3LockContended = true
                                                    phase3LockSkipped++
                                                }
                                                false -> Unit
                                                true -> {
                                                    staleReconciledDeleted++
                                                    log.info("account_delete_stale_reconciled_deleted ref={}", ref)
                                                }
                                            }
                                        }
                                    }
                                } catch (e: Throwable) {
                                    if (e is CancellationException) throw e
                                    staleFailed++
                                    log.error(
                                        "account_delete_stale_wipe_failed ref={} reason={}",
                                        ref,
                                        e.javaClass.simpleName,
                                        e,
                                    )
                                    try {
                                        outboxTx { conn -> recordError(conn, uid, e.javaClass.simpleName) }
                                    } catch (re: Throwable) {
                                        if (re is CancellationException) throw re
                                    }
                                }
                            }
                            ClerkUserStatus.Exists -> {
                                try {
                                    val deletedIntent = outboxTx { conn ->
                                        conn.execute(
                                            """
                                            DELETE FROM pending_account_deletions
                                            WHERE user_id = $1
                                              AND clerk_deleted = FALSE
                                              AND intent_version = $2
                                            """.trimIndent(),
                                            uid,
                                            observedVer,
                                        )
                                    }
                                    when {
                                        deletedIntent == null -> {
                                            phase3LockContended = true
                                            phase3LockSkipped++
                                        }
                                        deletedIntent > 0 -> {
                                            staleReconciledAborted++
                                            log.info("account_delete_stale_reconciled_preserved ref={}", ref)
                                        }
                                    }
                                } catch (e: Throwable) {
                                    if (e is CancellationException) throw e
                                    staleFailed++
                                }
                            }
                            is ClerkUserStatus.Failed -> {
                                staleFailed++
                                try {
                                    outboxTx { conn -> recordError(conn, uid, status.reason) }
                                } catch (re: Throwable) {
                                    if (re is CancellationException) throw re
                                }
                            }
                        }
                    }
                    if (phase3LockContended) {
                        log.warn(
                            "account_delete_sweep_phase3_lock_skipped skipped={} total={}",
                            phase3LockSkipped,
                            checkedStatuses.size,
                        )
                    }
                }
            }
        }

        // Phase 3b (No DB connection/lock held): close Valkey/local SSE streams for reconciled deletions.
        for (uid in reconciledCloseUsers) {
            currentCoroutineContext().ensureActive()
            closeStreamsSafely(uid, hashedUserRef(uid) ?: "unknown")
        }

        if (dbWiped > 0 || staleReconciledDeleted > 0 || staleReconciledAborted > 0 ||
            staleFailed > 0 || tombstonesPruned > 0 || phase1LockContended || phase3LockContended
        ) {
            log.info(
                "account_delete_sweep_completed db_wiped={} stale_deleted={} stale_aborted={} stale_failed={} pruned={} phase1_lock_contended={} phase3_lock_contended={}",
                dbWiped,
                staleReconciledDeleted,
                staleReconciledAborted,
                staleFailed,
                tombstonesPruned,
                phase1LockContended,
                phase3LockContended,
            )
        }

        return@withContext AccountDeletionSweepSummary(
            lockAcquired = true,
            dbWiped = dbWiped,
            staleReconciledDeleted = staleReconciledDeleted,
            staleReconciledAborted = staleReconciledAborted,
            staleFailed = staleFailed,
            tombstonesPruned = tombstonesPruned,
            phase1LockContended = phase1LockContended,
            phase3LockContended = phase3LockContended,
        )
    }

    /** Blocking entry point for synchronous CLI runners (`--purge-deleted`). */
    fun sweepPendingDeletionsBlocking(): AccountDeletionSweepSummary = runBlocking(Dispatchers.IO) {
        sweepPendingDeletions()
    }

    private fun recordLocalRevocation(userId: String, dbMarked: Boolean) {
        val nowMs = nowProvider().toEpochMilli()
        evictExpiredLocalRevocations(nowMs)
        recentlyRevokedUsers.compute(userId) { _, existing ->
            val preservedRevokedAt = existing?.revokedAtMs ?: nowMs
            LocalRevocation(
                revokedAtMs = preservedRevokedAt,
                dbMarked = dbMarked || (existing?.dbMarked == true),
            )
        }
    }

    private fun evictExpiredLocalRevocations(nowMs: Long) {
        val windowMs = tombstoneRetentionSeconds * 1_000L
        recentlyRevokedUsers.entries.removeIf { (_, entry) -> nowMs - entry.revokedAtMs > windowMs }
    }

    private suspend fun healLocalRevocationInDb(userId: String): Boolean =
        try {
            db.tx { conn ->
                conn.lockAccountLifecycle(userId)
                val needsMark = conn.query(
                    "SELECT 1 FROM pending_account_deletions WHERE user_id = \$1 AND clerk_deleted = TRUE",
                    userId,
                ).isEmpty()
                if (needsMark) {
                    markClerkDeleted(conn, userId)
                }
            }
            true
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            false
        }

    /**
     * Runs [block] in a short transaction holding a transaction-scoped outbox advisory lock.
     * Returns null when another runner currently holds the lock, so the pooled connection is
     * released between steps and request/auth queries are never starved.
     */
    private fun <T : Any> outboxTx(block: (Connection) -> T): T? {
        dataSource.connection.use { conn ->
            val prevAuto = conn.autoCommit
            conn.autoCommit = false
            try {
                val acquired = conn.prepareStatement("SELECT pg_try_advisory_xact_lock(?)").use { stmt ->
                    stmt.setLong(1, OUTBOX_ADVISORY_LOCK_ID)
                    stmt.executeQuery().use { rs -> rs.next() && rs.getBoolean(1) }
                }
                if (!acquired) {
                    conn.rollback()
                    return null
                }
                val result = block(conn)
                conn.commit()
                return result
            } catch (t: Throwable) {
                try {
                    conn.rollback()
                } catch (_: Throwable) {
                }
                throw t
            } finally {
                try {
                    conn.autoCommit = prevAuto
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun <T> inConnectionTx(block: (Connection) -> T): T {
        dataSource.connection.use { conn ->
            return inTx(conn) { block(conn) }
        }
    }

    private suspend fun closeStreamsSafely(userId: String, ref: String) {
        try {
            streamCloser?.closeUser(userId)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            log.warn("account_delete_close_streams_failed ref={}", ref, e)
        }
    }

    private suspend fun recordErrorSafely(userId: String, reason: String) {
        try {
            db.tx { conn -> recordError(conn, userId, reason) }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
        }
    }

    private fun finalizeFailedAttempt(
        conn: Connection,
        userId: String,
        confirmedExists: Boolean,
        reason: String,
    ) {
        conn.lockAccountLifecycle(userId)
        conn.execute(
            """
            UPDATE pending_account_deletions
            SET active_count = GREATEST(0, active_count - 1),
                attempt_count = CASE WHEN $2 THEN attempt_count ELSE attempt_count + 1 END,
                last_error = CASE WHEN $2 THEN last_error ELSE $3 END,
                updated_at = NOW()
            WHERE user_id = $1 AND clerk_deleted = FALSE
            """.trimIndent(),
            userId,
            confirmedExists,
            reason.take(256),
        )
        if (confirmedExists) {
            conn.execute(
                """
                DELETE FROM pending_account_deletions
                WHERE user_id = $1
                  AND clerk_deleted = FALSE
                  AND active_count = 0
                """.trimIndent(),
                userId,
            )
        }
    }

    private fun markClerkDeleted(conn: Connection, userId: String) {
        conn.lockAccountLifecycle(userId)
        conn.execute(
            """
            INSERT INTO pending_account_deletions (user_id, active_count, clerk_deleted, clerk_deleted_at, updated_at)
            VALUES ($1, 0, TRUE, NOW(), NOW())
            ON CONFLICT (user_id) DO UPDATE
                SET active_count = 0,
                    clerk_deleted = TRUE,
                    clerk_deleted_at = COALESCE(pending_account_deletions.clerk_deleted_at, NOW()),
                    updated_at = NOW()
            """.trimIndent(),
            userId,
        )
    }

    private fun recordError(conn: Connection, userId: String, reason: String) {
        conn.lockAccountLifecycle(userId)
        conn.execute(
            """
            UPDATE pending_account_deletions
            SET attempt_count = attempt_count + 1,
                last_error = $2,
                updated_at = NOW()
            WHERE user_id = $1
            """.trimIndent(),
            userId,
            reason.take(256),
        )
    }

    private fun wipeUserTablesAndCompleteOutbox(conn: Connection, userId: String): Map<String, Int> {
        conn.lockAccountLifecycle(userId)
        val exportRequests = conn.execute("DELETE FROM export_requests WHERE user_id = \$1", userId)
        val focus = conn.execute("DELETE FROM focus_sessions WHERE user_id = \$1", userId)
        val reminders = conn.execute("DELETE FROM reminders WHERE user_id = \$1", userId)
        val cardTags = conn.execute("DELETE FROM card_tags WHERE user_id = \$1", userId)
        val checklists = conn.execute("DELETE FROM checklist_items WHERE user_id = \$1", userId)
        val cards = conn.execute("DELETE FROM cards WHERE user_id = \$1", userId)
        val tags = conn.execute("DELETE FROM tags WHERE user_id = \$1", userId)
        val lanes = conn.execute("DELETE FROM lanes WHERE user_id = \$1", userId)
        val boards = conn.execute("DELETE FROM boards WHERE user_id = \$1", userId)

        conn.execute(
            """
            UPDATE pending_account_deletions
            SET db_deleted = TRUE,
                db_deleted_at = COALESCE(db_deleted_at, NOW()),
                last_error = NULL,
                updated_at = NOW()
            WHERE user_id = $1
            """.trimIndent(),
            userId,
        )

        return mapOf(
            "export_requests" to exportRequests,
            "focus_sessions" to focus,
            "reminders" to reminders,
            "card_tags" to cardTags,
            "checklist_items" to checklists,
            "cards" to cards,
            "tags" to tags,
            "lanes" to lanes,
            "boards" to boards,
        )
    }

    private fun <T> inTx(conn: Connection, block: () -> T): T {
        val prevAuto = conn.autoCommit
        conn.autoCommit = false
        return try {
            val res = block()
            conn.commit()
            res
        } catch (t: Throwable) {
            try {
                conn.rollback()
            } catch (_: Throwable) {
            }
            throw t
        } finally {
            try {
                conn.autoCommit = prevAuto
            } catch (_: Throwable) {
            }
        }
    }

    private data class LocalRevocation(
        val revokedAtMs: Long,
        val dbMarked: Boolean,
    )

    companion object {
        const val OUTBOX_ADVISORY_LOCK_ID = 0x5641424F44454C53L
        const val DEFAULT_STALE_INTENT_GRACE_SECONDS = 120L
        const val DEFAULT_TOMBSTONE_RETENTION_SECONDS =
            JwtVerifier.MAX_TOKEN_TTL_SECS + 2 * JwtVerifier.CLOCK_LEEWAY_SECS
        const val DEFAULT_BATCH_SIZE = 50
        const val DEFAULT_STALE_CHECK_BATCH_SIZE = 10
        const val SWEEP_INTERVAL_MILLIS = 60_000L
        private const val MARK_CLERK_MAX_ATTEMPTS = 3
        private const val MARK_CLERK_RETRY_DELAY_MS = 100L

        private val ZERO_COUNTS = mapOf(
            "export_requests" to 0,
            "focus_sessions" to 0,
            "reminders" to 0,
            "card_tags" to 0,
            "checklist_items" to 0,
            "tags" to 0,
            "cards" to 0,
            "lanes" to 0,
            "boards" to 0,
        )
    }
}
