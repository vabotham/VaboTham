package com.vabotham.shared.data

import com.vabotham.core.AgendaResponse
import com.vabotham.core.Board
import com.vabotham.core.BoardDetail
import com.vabotham.core.CardView
import com.vabotham.core.FocusCardItem
import com.vabotham.core.FocusSession
import com.vabotham.core.FocusStats
import com.vabotham.core.VaboThamJson
import com.vabotham.core.Page
import com.vabotham.core.Reminder
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest

/** File-backed per-user cache with atomic replacements; user directories are hashed. */
class FileWorkspaceCache(
    private val rootDir: File,
    private val enforceOwnerOnlyPermissions: Boolean = true,
) : WorkspaceCache {
    private fun userDir(userId: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(userId.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it) }
        return File(rootDir, hash)
    }

    private val ioLock = Any()

    private fun file(userId: String, name: String): File = File(userDir(userId), name)

    private fun ensureOwnerDir(dir: File) {
        if (!dir.exists()) dir.mkdirs()
        if (enforceOwnerOnlyPermissions) {
            try {
                Files.setPosixFilePermissions(
                    dir.toPath(),
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE),
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun <T> writeJson(target: File, value: T, serializer: kotlinx.serialization.KSerializer<T>): Boolean {
        return synchronized(ioLock) {
            var tmp: java.nio.file.Path? = null
            try {
                val parent = target.parentFile ?: return@synchronized false
                ensureOwnerDir(parent)
                tmp = Files.createTempFile(parent.toPath(), "${target.name}.", ".tmp")
                val json = VaboThamJson.encodeToString(serializer, value)
                Files.write(tmp, json.toByteArray(Charsets.UTF_8))
                if (enforceOwnerOnlyPermissions) {
                    try {
                        Files.setPosixFilePermissions(
                            tmp,
                            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                        )
                    } catch (_: Exception) {
                    }
                }
                try {
                    Files.move(
                        tmp,
                        target.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                } catch (_: Exception) {
                    Files.move(tmp, target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                true
            } catch (_: Exception) {
                try { tmp?.let { Files.deleteIfExists(it) } } catch (_: Exception) {
                }
                false
            }
        }
    }

    private fun <T> readJson(target: File, deserializer: kotlinx.serialization.KSerializer<T>): T? {
        if (!target.isFile) return null
        return try {
            VaboThamJson.decodeFromString(deserializer, target.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            try { target.delete() } catch (_: Exception) {
            }
            null
        }
    }

    private fun deleteRecursively(file: File) {
        try {
            if (file.isDirectory) file.listFiles()?.forEach { deleteRecursively(it) }
            file.delete()
        } catch (_: Exception) {
        }
    }

    override fun saveBoards(userId: String, boards: List<Board>) {
        writeJson(file(userId, "boards.json"), boards, kotlinx.serialization.builtins.ListSerializer(Board.serializer()))
    }

    override fun loadBoards(userId: String): List<Board>? =
        readJson(file(userId, "boards.json"), kotlinx.serialization.builtins.ListSerializer(Board.serializer()))

    override fun saveAgenda(userId: String, agenda: AgendaResponse) {
        writeJson(file(userId, "agenda.json"), agenda, AgendaResponse.serializer())
    }

    override fun loadAgenda(userId: String): AgendaResponse? =
        readJson(file(userId, "agenda.json"), AgendaResponse.serializer())

    override fun saveBoardDetail(userId: String, detail: BoardDetail) {
        writeJson(file(userId, "board_${detail.board.id}.json"), detail, BoardDetail.serializer())
    }

    override fun loadBoardDetail(userId: String, boardId: String): BoardDetail? =
        readJson(file(userId, "board_$boardId.json"), BoardDetail.serializer())

    override fun saveReminders(userId: String, reminders: List<Reminder>) {
        writeJson(file(userId, "reminders.json"), reminders, kotlinx.serialization.builtins.ListSerializer(Reminder.serializer()))
    }

    override fun loadReminders(userId: String): List<Reminder>? =
        readJson(file(userId, "reminders.json"), kotlinx.serialization.builtins.ListSerializer(Reminder.serializer()))

    override fun saveArchivedPage(userId: String, boardId: String, page: Page<CardView>) {
        writeJson(file(userId, "archived_$boardId.json"), page, Page.serializer(CardView.serializer()))
    }

    override fun loadArchivedPage(userId: String, boardId: String): Page<CardView>? =
        readJson(file(userId, "archived_$boardId.json"), Page.serializer(CardView.serializer()))

    override fun saveFocusStats(userId: String, boardId: String, rangeDays: Int, stats: FocusStats, heatmapYear: Int?) {
        writeJson(file(userId, "focus_stats_${boardId}_${rangeDays}_${heatmapYear ?: "current"}.json"), stats, FocusStats.serializer())
    }

    override fun loadFocusStats(userId: String, boardId: String, rangeDays: Int, heatmapYear: Int?): FocusStats? =
        readJson(file(userId, "focus_stats_${boardId}_${rangeDays}_${heatmapYear ?: "current"}.json"), FocusStats.serializer())

    override fun saveFocusCards(userId: String, boardId: String, cards: List<FocusCardItem>) {
        writeJson(file(userId, "focus_cards_$boardId.json"), cards, kotlinx.serialization.builtins.ListSerializer(FocusCardItem.serializer()))
    }

    override fun loadFocusCards(userId: String, boardId: String): List<FocusCardItem>? =
        readJson(file(userId, "focus_cards_$boardId.json"), kotlinx.serialization.builtins.ListSerializer(FocusCardItem.serializer()))

    override fun saveFocusSessions(userId: String, boardId: String, sessions: List<FocusSession>) {
        writeJson(file(userId, "focus_sessions_$boardId.json"), sessions, kotlinx.serialization.builtins.ListSerializer(FocusSession.serializer()))
    }

    override fun loadFocusSessions(userId: String, boardId: String): List<FocusSession>? =
        readJson(file(userId, "focus_sessions_$boardId.json"), kotlinx.serialization.builtins.ListSerializer(FocusSession.serializer()))

    override fun savePendingFocusSessions(userId: String, sessions: List<FocusSession>) {
        writeJson(file(userId, "pending_focus_sessions.json"), sessions, kotlinx.serialization.builtins.ListSerializer(FocusSession.serializer()))
    }

    override fun loadPendingFocusSessions(userId: String): List<FocusSession> =
        readJson(file(userId, "pending_focus_sessions.json"), kotlinx.serialization.builtins.ListSerializer(FocusSession.serializer())).orEmpty()

    override fun saveActiveFocusTimer(userId: String, record: FocusTimerCacheRecord?) {
        if (record == null) {
            synchronized(ioLock) {
                try { file(userId, "active_focus_timer.json").delete() } catch (_: Exception) {
                }
            }
        } else {
            writeJson(file(userId, "active_focus_timer.json"), record, FocusTimerCacheRecord.serializer())
        }
    }

    override fun loadActiveFocusTimer(userId: String): FocusTimerCacheRecord? =
        readJson(file(userId, "active_focus_timer.json"), FocusTimerCacheRecord.serializer())

    override fun wipeUser(userId: String) {
        synchronized(ioLock) { deleteRecursively(userDir(userId)) }
    }

    override fun wipeAll() {
        synchronized(ioLock) { deleteRecursively(rootDir) }
    }
}

object AndroidWorkspaceCache {
    @Volatile private var appContext: android.content.Context? = null

    fun init(context: android.content.Context) {
        appContext = context.applicationContext
    }

    fun contextOrNull(): android.content.Context? = appContext
}

actual fun createWorkspaceCache(): WorkspaceCache {
    val context = AndroidWorkspaceCache.contextOrNull()
        ?: error("AndroidWorkspaceCache.init(context) must be called")
    return FileWorkspaceCache(File(context.filesDir, "workspace_cache"), enforceOwnerOnlyPermissions = false)
}
