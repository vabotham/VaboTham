package com.vabotham.app

import com.vabotham.shared.platform.SaveFileResult
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidExportSaveViewModelTest {
    @Test
    fun writesPayloadAndEmitsSaved() {
        val vm = AndroidExportSaveViewModel(Dispatchers.Unconfined)
        val written = StringBuilder()
        vm.prepare("export-bytes")
        vm.completeWithWriter(uriPresent = true) { content, _ -> written.append(content) }

        assertEquals("export-bytes", written.toString())
        assertEquals(SaveFileResult.Saved, vm.events.value.result)
        assertEquals(1L, vm.events.value.id)
    }

    @Test
    fun cancelledPickerEmitsCancelled() {
        val vm = AndroidExportSaveViewModel(Dispatchers.Unconfined)
        vm.prepare("export-bytes")
        vm.completeWithWriter(uriPresent = false) { _, _ -> error("must not write") }

        assertEquals(SaveFileResult.Cancelled, vm.events.value.result)
    }

    @Test
    fun missingPendingPayloadAfterProcessDeathEmitsFailed() {
        val vm = AndroidExportSaveViewModel(Dispatchers.Unconfined)
        vm.completeWithWriter(uriPresent = true) { _, _ -> error("must not write") }

        assertEquals(SaveFileResult.Failed, vm.events.value.result)
    }

    @Test
    fun writeFailureEmitsFailed() {
        val vm = AndroidExportSaveViewModel(Dispatchers.Unconfined)
        vm.prepare("export-bytes")
        vm.completeWithWriter(uriPresent = true) { _, _ -> error("disk full") }

        assertEquals(SaveFileResult.Failed, vm.events.value.result)
    }

    @Test
    fun clearSuppressesLatePickerResultAndClearsPayload() {
        val vm = AndroidExportSaveViewModel(Dispatchers.Unconfined)
        vm.prepare("old-account-export")
        vm.clear()
        vm.completeWithWriter(uriPresent = true) { _, _ -> error("must not write after sign-out") }

        assertEquals(0L, vm.events.value.id)
        vm.prepare("new-account-export")
        var written: String? = null
        vm.completeWithWriter(uriPresent = true) { content, _ -> written = content }
        assertEquals("new-account-export", written)
        assertEquals(SaveFileResult.Saved, vm.events.value.result)
    }

    @Test
    fun clearAndNewPrepareDuringInFlightWriteSuppressesStaleEvent() {
        val vm = AndroidExportSaveViewModel(Dispatchers.Unconfined)
        var newAccountWritten: String? = null
        vm.prepare("old-account-export")
        vm.completeWithWriter(uriPresent = true) { content, _ ->
            assertEquals("old-account-export", content)
            vm.clear()
            vm.prepare("new-account-export")
            vm.completeWithWriter(uriPresent = true) { newContent, _ ->
                newAccountWritten = newContent
            }
        }

        assertEquals("new-account-export", newAccountWritten)
        assertEquals(1L, vm.events.value.id)
        assertEquals(SaveFileResult.Saved, vm.events.value.result)
    }

    @Test
    fun startFailedEmitsFailedWithoutLeakingPayload() {
        val vm = AndroidExportSaveViewModel(Dispatchers.Unconfined)
        vm.prepare("export-bytes")
        vm.startFailed()

        assertEquals(SaveFileResult.Failed, vm.events.value.result)
        vm.completeWithWriter(uriPresent = true) { _, _ -> error("must not write") }
        assertEquals(SaveFileResult.Failed, vm.events.value.result)
    }
}
