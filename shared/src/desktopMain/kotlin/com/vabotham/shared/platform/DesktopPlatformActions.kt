package com.vabotham.shared.platform

import com.vabotham.core.Limits
import com.vabotham.shared.i18n.loadFilePickerCopy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.awt.Desktop
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

object DesktopPlatformActions {
    fun default(): PlatformActions {
        val saveEvents = MutableStateFlow(FileSaveEvent(0L, SaveFileResult.Cancelled))
        val saveIds = AtomicLong(0L)
        return PlatformActions(
            openLink = ::openLink,
            pickFile = ::pickJsonFile,
            saveFile = { suggestedName, _mimeType, content ->
                saveTextFile(suggestedName, content) { result ->
                    saveEvents.value = FileSaveEvent(saveIds.incrementAndGet(), result)
                }
            },
            fileSaveEvents = saveEvents,
            notify = { title, body -> if (!appNotificationsEnabled()) false else DesktopPlatformHooks.notifySend(title, body) },
            notifyWithResult = { title, body, onResult ->
                Thread({
                    val sent = appNotificationsEnabled() && DesktopPlatformHooks.notifySend(title, body)
                    SwingUtilities.invokeLater { onResult(sent) }
                }, "vabotham-test-notification").apply { isDaemon = true }.start()
            },
        )
    }

    fun openLink(rawUrl: String) {
        if (!rawUrl.startsWith("http://", ignoreCase = true) && !rawUrl.startsWith("https://", ignoreCase = true)) return
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(java.net.URI.create(rawUrl))
                return
            }
        } catch (_: Exception) {
        }
        try {
            ProcessBuilder("xdg-open", rawUrl).start()
        } catch (_: Exception) {
        }
    }

    private fun pickJsonFile(mime: String, onPicked: (String, ByteArray) -> Unit) {
        try {
            val chooser = JFileChooser()
            val copy = try {
                runBlocking { loadFilePickerCopy() }
            } catch (_: Exception) {
                null
            }
            if (copy != null) {
                chooser.dialogTitle = copy.trelloDialogTitle
                chooser.fileFilter = FileNameExtensionFilter(copy.trelloFilterName, "json")
            }
            chooser.isMultiSelectionEnabled = false
            if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
            val file: File = chooser.selectedFile ?: return
            // Always read bounded so a growing file, symlink, or special file cannot exhaust heap;
            // the +1 sentinel lets the shared parser reject oversized imports with its standard error.
            val bytes = file.inputStream().use { it.readNBytes(Limits.MAX_TRELLO_IMPORT_BYTES + 1) }
            onPicked(file.name, bytes)
        } catch (_: Exception) {
        }
    }

    private fun saveTextFile(suggestedName: String, content: String, onResult: (SaveFileResult) -> Unit) {
        try {
            SwingUtilities.invokeLater {
                try {
                    val chooser = JFileChooser()
                    val copy = try {
                        runBlocking { loadFilePickerCopy() }
                    } catch (_: Exception) {
                        null
                    }
                    if (copy != null) {
                        chooser.dialogTitle = copy.exportDialogTitle
                        chooser.fileFilter = FileNameExtensionFilter(copy.exportFilterName, "json")
                    }
                    val safeName = suggestedName
                        .substringAfterLast('/')
                        .substringAfterLast('\\')
                        .trim()
                        .ifEmpty { "vabotham-export.json" }
                    val home = System.getProperty("user.home")?.takeIf { it.isNotBlank() }
                    chooser.selectedFile = if (home != null) File(home, safeName) else File(safeName)
                    chooser.isMultiSelectionEnabled = false
                    if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) {
                        onResult(SaveFileResult.Cancelled)
                        return@invokeLater
                    }
                    val selected = chooser.selectedFile
                    if (selected == null) {
                        onResult(SaveFileResult.Failed)
                        return@invokeLater
                    }
                    val target = if (selected.name.endsWith(".json", ignoreCase = true)) {
                        selected
                    } else {
                        File(selected.parentFile, selected.name + ".json")
                    }
                    Thread({
                        val result = try {
                            target.writeText(content, Charsets.UTF_8)
                            SaveFileResult.Saved
                        } catch (_: Throwable) {
                            SaveFileResult.Failed
                        }
                        onResult(result)
                    }, "vabotham-export-write").apply { isDaemon = true }.start()
                } catch (_: Throwable) {
                    onResult(SaveFileResult.Failed)
                }
            }
        } catch (_: Throwable) {
            onResult(SaveFileResult.Failed)
        }
    }
}
