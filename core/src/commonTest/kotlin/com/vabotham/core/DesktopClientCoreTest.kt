package com.vabotham.core

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopClientCoreTest {
    private fun runSuspend(block: suspend () -> Unit) {
        var error: Throwable? = null
        var completed = false
        block.startCoroutine(object : Continuation<Unit> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<Unit>) {
                completed = true
                error = result.exceptionOrNull()
            }
        })
        check(completed) { "synchronous test block did not complete" }
        error?.let { throw it }
    }

    @Test
    fun undoStackSupportsUndoRedoAndBounds() = runSuspend {
        val stack = UndoStack<String>(maxEntries = 2)
        var value = 0
        stack.push(UndoStack.Entry("first", { value -= 1 }, { value += 1 }))
        stack.push(UndoStack.Entry("second", { value -= 2 }, { value += 2 }))
        stack.push(UndoStack.Entry("third", { value -= 3 }, { value += 3 }))
        assertEquals("third", stack.undoLast())
        assertEquals(-3, value)
        assertEquals("second", stack.undoLast())
        assertEquals(-5, value)
        assertFalse(stack.canUndo)
        assertEquals("second", stack.redoLast())
        assertEquals(-3, value)
        assertEquals("third", stack.redoLast())
        assertEquals(0, value)
        stack.clear()
        assertNull(stack.undoLast())
    }

    @Test
    fun focusTimerStateMachine() {
        val machine = FocusTimerMachine()
        machine.start("c1", "Deep Work", 60)
        assertEquals(FocusState.Running, machine.state)
        repeat(30) { assertFalse(machine.tickOneSecond()) }
        assertEquals(30, machine.remainingSeconds)
        machine.pause()
        assertEquals(FocusState.Paused, machine.state)
        assertFalse(machine.tickOneSecond())
        machine.resume()
        var completed = false
        repeat(30) { completed = machine.tickOneSecond() }
        assertTrue(completed)
        assertEquals(FocusState.Completed, machine.state)
        assertEquals("00:00", machine.formatMmSs())
        machine.reset()
        assertEquals(FocusState.Idle, machine.state)
        assertEquals("01:05", FocusTimerMachine.formatMmSs(65))
    }

    @Test
    fun reminderRepeatDbValuesAndPatchDefaults() {
        assertEquals(ReminderRepeat.Daily, ReminderRepeat.fromDbStr("daily"))
        assertEquals(ReminderRepeat.None, ReminderRepeat.fromDbStr("unknown"))
        assertEquals("weekly", ReminderRepeat.Weekly.dbStr)
        assertEquals("yearly", ReminderRepeat.Yearly.dbStr)
        val patch = CardPatch(title = "x", dueAt = PatchOpt.Clear)
        assertEquals(PatchOpt.Clear, patch.dueAt)
        assertEquals(PatchOpt.Unset, BoardPatch().themeAccent)
    }
}
