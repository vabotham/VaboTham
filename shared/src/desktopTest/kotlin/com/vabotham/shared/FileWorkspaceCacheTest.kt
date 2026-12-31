package com.vabotham.shared

import com.vabotham.core.AgendaResponse
import com.vabotham.core.Board
import com.vabotham.core.BoardDetail
import com.vabotham.core.BoardTemplate
import com.vabotham.core.FocusSession
import com.vabotham.core.FocusStats
import com.vabotham.core.Page
import com.vabotham.core.UtcTime
import com.vabotham.shared.data.FileWorkspaceCache
import com.vabotham.shared.data.FocusTimerCacheRecord
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileWorkspaceCacheTest {
    @Test
    fun fileCacheRoundTripsPerUserSnapshotsWithRestrictedPermissionsAndWipes() {
        val root = Files.createTempDirectory("vabotham-cache-test").toFile()
        try {
            val cache = FileWorkspaceCache(root)
            val now = UtcTime.nowUtcIso()
            val board = Board(
                id = "b1",
                name = "Private Board Title",
                template = BoardTemplate.ClassicKanban,
                syncRev = 7L,
                createdAt = now,
                updatedAt = now,
            )
            cache.saveBoards("user-secret-id", listOf(board))
            cache.saveAgenda("user-secret-id", AgendaResponse(overdueCount = 2, todayCount = 1))
            cache.saveBoardDetail("user-secret-id", BoardDetail(board = board))
            cache.saveReminders("user-secret-id", emptyList())
            cache.saveArchivedPage("user-secret-id", "b1", Page())
            cache.saveFocusStats("user-secret-id", "b1", 7, FocusStats())
            cache.saveFocusSessions(
                "user-secret-id",
                "b1",
                listOf(
                    FocusSession(
                        id = "fs1",
                        boardId = "b1",
                        cardId = "c1",
                        startedAt = now,
                        endedAt = now,
                        plannedSeconds = 1500,
                        focusedSeconds = 600,
                        status = "stopped",
                    ),
                ),
            )
            cache.savePendingFocusSessions("user-secret-id", emptyList())
            cache.saveActiveFocusTimer(
                "user-secret-id",
                FocusTimerCacheRecord(boardId = "b1", cardId = "c1", cardTitle = "Secret card", plannedSeconds = 1500, remainingSeconds = 600),
            )

            assertEquals(listOf(board), cache.loadBoards("user-secret-id"))
            assertEquals(2, cache.loadAgenda("user-secret-id")?.overdueCount)
            assertEquals(1, cache.loadAgenda("user-secret-id")?.todayCount)
            assertEquals("b1", cache.loadBoardDetail("user-secret-id", "b1")?.board?.id)
            assertEquals("fs1", cache.loadFocusSessions("user-secret-id", "b1")?.single()?.id)
            assertEquals("c1", cache.loadActiveFocusTimer("user-secret-id")?.cardId)
            assertNull(cache.loadBoards("other-user"))

            // User directory is hashed (never the raw user id) and owner-only.
            val dirs = root.listFiles().orEmpty().filter { it.isDirectory }
            assertEquals(1, dirs.size)
            assertFalse(dirs.single().name.contains("user-secret-id"))
            assertFalse(dirs.single().listFiles().orEmpty().any { it.name.contains("secret") })
            try {
                val perms = Files.getPosixFilePermissions(dirs.single().toPath())
                assertTrue(PosixFilePermission.GROUP_READ !in perms && PosixFilePermission.OTHERS_READ !in perms)
                val boardsFile = dirs.single().listFiles().orEmpty().first { it.name == "boards.json" }
                val filePerms = Files.getPosixFilePermissions(boardsFile.toPath())
                assertTrue(PosixFilePermission.GROUP_READ !in filePerms && PosixFilePermission.OTHERS_READ !in filePerms)
            } catch (_: UnsupportedOperationException) {
            }

            cache.wipeUser("user-secret-id")
            assertNull(cache.loadBoards("user-secret-id"))
            assertTrue(root.listFiles().orEmpty().isEmpty())

            cache.saveBoards("u2", listOf(board))
            cache.wipeAll()
            assertFalse(root.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
