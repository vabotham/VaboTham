package com.vabotham.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncFocusCoreTest {
    @Test
    fun lanePrefixResolutionValidatesModesBuiltinsAndEmoji() {
        assertEquals(LanePrefixSpec("color", null, null), LaneIcons.resolve())
        assertEquals(
            LanePrefixSpec("icon", "builtin", "check-circle"),
            LaneIcons.resolve("icon", "builtin", "check-circle"),
        )
        assertEquals(
            LanePrefixSpec("icon", "emoji", "🚀"),
            LaneIcons.resolve("icon", "emoji", "🚀"),
        )
        assertEquals(LanePrefixSpec("none", null, null), LaneIcons.resolve("none", "builtin", "inbox"))

        val badMode = assertFailsWith<KntException> { LaneIcons.validateMode("image") }
        assertEquals("validation_error", badMode.code)
        assertTrue(badMode.message.contains("prefix_mode"))

        assertFailsWith<KntException> { LaneIcons.validateValue("builtin", "not-an-icon") }
        assertFailsWith<KntException> { LaneIcons.validateValue("emoji", "abc") }
        assertFailsWith<KntException> { LaneIcons.validateEmoji("\u0001") }
        assertEquals(1, LaneIcons.graphemeClusters("👩‍💻"))
        assertEquals(2, LaneIcons.graphemeClusters("🇺🇸"))
        assertFailsWith<KntException> { LaneIcons.validateEmoji("🚀🎯⭐") }
    }

    @Test
    fun lanePrefixPatchPreservesOrClearsExistingIcon() {
        assertEquals(
            LanePrefixSpec("icon", "emoji", "🎯"),
            LaneIcons.resolve(null, null, null, existingMode = "icon", existingKind = "emoji", existingValue = "🎯"),
        )
        assertEquals(
            LanePrefixSpec("color", null, null),
            LaneIcons.resolve("color", "builtin", "inbox"),
        )
    }

    @Test
    fun templateDefaultsMixBuiltinsAndEmojis() {
        val classic = BoardTemplateLanes.forTemplate(BoardTemplate.ClassicKanban)
        assertEquals(listOf("To Do", "In Progress", "Done"), classic.map { it.name })
        assertEquals("builtin", classic[0].iconKind)
        assertEquals("inbox", classic[0].iconValue)
        assertEquals("builtin", classic[1].iconKind)
        assertEquals("play", classic[1].iconValue)
        assertTrue(classic[2].isDone)
        assertEquals("check-circle", classic[2].iconValue)

        val retro = BoardTemplateLanes.forTemplate(BoardTemplate.RetroStartStopContinue)
        assertEquals(listOf("Start", "Stop", "Continue"), retro.map { it.name })
        assertEquals(listOf("builtin", "builtin", "builtin"), retro.map { it.iconKind })
        val weekly = BoardTemplateLanes.forTemplate(BoardTemplate.WeeklyPlanner)
        assertEquals(listOf("This week", "Today", "Done"), weekly.map { it.name })
        assertTrue(weekly[2].isDone)
        val routines = BoardTemplateLanes.forTemplate(BoardTemplate.DailyRoutines)
        assertEquals(listOf("Morning", "Afternoon", "Evening", "Done"), routines.map { it.name })
        assertTrue(routines[3].isDone)
        val study = BoardTemplateLanes.forTemplate(BoardTemplate.StudyLearning)
        assertEquals(listOf("To study", "Practicing", "Reviewed"), study.map { it.name })
        assertTrue(study[2].isDone)
        assertTrue(BoardTemplateLanes.forTemplate(BoardTemplate.Blank).isEmpty())
        assertNull(LaneIcons.BUILTIN.firstOrNull { it.isEmpty() })
        assertEquals(24, LaneIcons.BUILTIN.size)
        assertEquals(24, LaneIcons.BUILTIN.toSet().size)
    }

    @Test
    fun focusValidationEnforcesThresholdsStatusAndTimestamps() {
        FocusValidation.validateSession(
            plannedSeconds = 1500,
            focusedSeconds = 60,
            status = "stopped",
            startedAt = "2026-12-25T01:00:00Z",
            endedAt = "2026-12-25T01:01:00Z",
        )
        assertFailsWith<KntException> {
            FocusValidation.validateSession(1500, 59, "stopped", "2026-12-25T01:00:00Z", "2026-12-25T01:01:00Z")
        }
        assertFailsWith<KntException> {
            FocusValidation.validateSession(1500, 900, "paused", "2026-12-25T01:00:00Z", "2026-12-25T01:15:00Z")
        }
        assertFailsWith<KntException> {
            FocusValidation.validateSession(1500, 900, "completed", "2026-12-25T01:15:00Z", "2026-12-25T01:00:00Z")
        }
        assertFailsWith<KntException> {
            FocusValidation.validateSession(30, 60, "completed", "2026-12-25T01:00:00Z", "2026-12-25T01:01:00Z")
        }
    }

    @Test
    fun focusTimerMachineCompletionAndRestore() {
        val machine = FocusTimerMachine()
        machine.start("c1", "Deep Work", 60)
        assertEquals(FocusState.Running, machine.state)
        repeat(59) { machine.tickOneSecond() }
        assertEquals(1, machine.remainingSeconds)
        assertTrue(machine.tickOneSecond())
        assertEquals(FocusState.Completed, machine.state)
        assertEquals(0, machine.remainingSeconds)

        machine.restore("c2", "Paused task", 120, FocusState.Paused)
        assertEquals(FocusState.Paused, machine.state)
        assertEquals(120, machine.remainingSeconds)
        machine.complete()
        assertEquals(FocusState.Completed, machine.state)
        assertEquals(0, machine.remainingSeconds)

        machine.restore("c3", "Zero", 0, FocusState.Running)
        assertEquals(FocusState.Completed, machine.state)

        // Extend running & paused sessions, clamped to MAX_FOCUS_SECONDS; ignored when Idle/Completed.
        assertEquals(0, machine.extend(300))
        machine.start("c4", "Extend", Validation.MAX_FOCUS_SECONDS - 120)
        assertEquals(120, machine.extend(300))
        assertEquals(Validation.MAX_FOCUS_SECONDS, machine.remainingSeconds)
        machine.pause()
        assertEquals(0, machine.extend(300))
        machine.start("c5", "Normal", 600)
        assertEquals(300, machine.extend(300))
        assertEquals(900, machine.remainingSeconds)
        machine.pause()
        assertEquals(FocusState.Paused, machine.state)
        assertEquals(300, machine.extend(300))
        assertEquals(1200, machine.remainingSeconds)
        assertEquals(FocusState.Paused, machine.state)
    }
}
