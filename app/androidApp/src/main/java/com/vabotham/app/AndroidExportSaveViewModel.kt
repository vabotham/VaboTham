package com.vabotham.app

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import com.vabotham.shared.platform.FileSaveEvent
import com.vabotham.shared.platform.SaveFileResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Survives configuration changes while the system CreateDocument picker is open; cleared on sign-out. */
class AndroidExportSaveViewModel @JvmOverloads constructor(
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val lock = Any()
    private var pendingContent: String? = null
    private var writeJob: Job? = null
    private var generation = 0L
    private var suppressNextPickerResult = false
    private var nextId = 0L
    private val _events = MutableStateFlow(FileSaveEvent(0L, SaveFileResult.Cancelled))
    val events: StateFlow<FileSaveEvent> = _events.asStateFlow()

    fun prepare(content: String) {
        synchronized(lock) {
            writeJob?.cancel()
            writeJob = null
            suppressNextPickerResult = false
            pendingContent = content
            generation += 1
        }
    }

    fun startFailed() {
        synchronized(lock) {
            writeJob?.cancel()
            writeJob = null
            pendingContent = null
            suppressNextPickerResult = false
            generation += 1
            emitLocked(SaveFileResult.Failed)
        }
    }

    fun complete(resolver: ContentResolver, uri: Uri?) {
        if (uri == null) {
            completeWithWriter(uriPresent = false) { _, _ -> }
            return
        }
        completeWithWriter(uriPresent = true) { content, isCurrent ->
            if (!isCurrent()) throw CancellationException("export save cleared")
            val out = resolver.openOutputStream(uri, "wt") ?: error("no output stream")
            out.writer(Charsets.UTF_8).use { writer ->
                var offset = 0
                while (offset < content.length) {
                    if (!isCurrent()) throw CancellationException("export save cleared")
                    val end = minOf(offset + 16_384, content.length)
                    writer.write(content, offset, end - offset)
                    offset = end
                }
            }
        }
    }

    internal fun completeWithWriter(uriPresent: Boolean, write: (String, () -> Boolean) -> Unit) {
        synchronized(lock) {
            if (suppressNextPickerResult) {
                suppressNextPickerResult = false
                return
            }
            val content = pendingContent
            pendingContent = null
            if (!uriPresent) {
                emitLocked(SaveFileResult.Cancelled)
                return
            }
            if (content == null) {
                // Process death can restore the picker result without the in-memory payload.
                emitLocked(SaveFileResult.Failed)
                return
            }
            writeJob?.cancel()
            val saveGeneration = generation
            writeJob = scope.launch {
                val result = try {
                    write(content) { synchronized(lock) { saveGeneration == generation } }
                    SaveFileResult.Saved
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    SaveFileResult.Failed
                }
                synchronized(lock) {
                    if (saveGeneration == generation) emitLocked(result)
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            pendingContent = null
            suppressNextPickerResult = true
            generation += 1
            writeJob?.cancel()
            writeJob = null
        }
    }

    private fun emitLocked(result: SaveFileResult) {
        nextId += 1
        _events.value = FileSaveEvent(nextId, result)
    }

    override fun onCleared() {
        synchronized(lock) {
            pendingContent = null
            generation += 1
            writeJob?.cancel()
            writeJob = null
        }
        scope.cancel()
        super.onCleared()
    }
}
