package com.vabotham.core

enum class FocusState { Idle, Running, Paused, Completed }

/** Pure Focus Timer state machine. */
class FocusTimerMachine {
    var state: FocusState = FocusState.Idle
        private set
    var cardId: String = ""
        private set
    var cardTitle: String = ""
        private set
    var remainingSeconds: Int = 0
        private set

    fun start(cardId: String, cardTitle: String, durationSeconds: Int) {
        val valid = Validation.focusSeconds(durationSeconds)
        this.cardId = cardId
        this.cardTitle = cardTitle
        this.remainingSeconds = valid
        this.state = FocusState.Running
    }

    fun pause() {
        if (state == FocusState.Running) state = FocusState.Paused
    }

    fun resume() {
        if (state == FocusState.Paused && remainingSeconds > 0) state = FocusState.Running
    }

    /** Extends a running or paused session (clamped to MAX_FOCUS_SECONDS) and returns the seconds added. */
    fun extend(extraSeconds: Int): Int {
        if ((state != FocusState.Running && state != FocusState.Paused) || extraSeconds <= 0) return 0
        val next = (remainingSeconds + extraSeconds).coerceAtMost(Validation.MAX_FOCUS_SECONDS)
        val added = (next - remainingSeconds).coerceAtLeast(0)
        remainingSeconds = next
        return added
    }

    fun reset() {
        state = FocusState.Idle
        cardId = ""
        cardTitle = ""
        remainingSeconds = 0
    }

    /** Marks a running/paused timer as naturally completed (used by OS service completion). */
    fun complete() {
        if (state == FocusState.Running || state == FocusState.Paused) {
            remainingSeconds = 0
            state = FocusState.Completed
        }
    }

    /** Crash-recovery restore for a persisted active session (keeps remaining seconds/state). */
    fun restore(cardId: String, cardTitle: String, remainingSeconds: Int, state: FocusState) {
        this.cardId = cardId
        this.cardTitle = cardTitle
        this.remainingSeconds = remainingSeconds.coerceIn(0, Validation.MAX_FOCUS_SECONDS)
        this.state = when (state) {
            FocusState.Running -> if (this.remainingSeconds > 0) FocusState.Running else FocusState.Completed
            FocusState.Paused -> if (this.remainingSeconds > 0) FocusState.Paused else FocusState.Completed
            FocusState.Completed -> FocusState.Completed
            FocusState.Idle -> FocusState.Idle
        }
    }

    /** Returns true on the tick when the timer reaches 0 (Completed). */
    fun tickOneSecond(): Boolean {
        if (state != FocusState.Running) return false
        if (remainingSeconds > 0) remainingSeconds -= 1
        if (remainingSeconds <= 0) {
            state = FocusState.Completed
            return true
        }
        return false
    }

    fun formatMmSs(): String = formatMmSs(remainingSeconds)

    companion object {
        fun formatMmSs(seconds: Int): String {
            val clamped = seconds.coerceAtLeast(0)
            val mins = clamped / 60
            val secs = clamped % 60
            return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
        }
    }
}
