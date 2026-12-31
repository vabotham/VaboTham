package com.vabotham.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FocusSession(
    val id: String,
    @SerialName("user_id") val userId: String? = null,
    @SerialName("board_id") val boardId: String = "",
    @SerialName("board_name") val boardName: String? = null,
    @SerialName("board_theme_accent") val boardThemeAccent: String? = null,
    @SerialName("board_prefix_mode") val boardPrefixMode: String = "color",
    @SerialName("board_icon_kind") val boardIconKind: String? = null,
    @SerialName("board_icon_value") val boardIconValue: String? = null,
    @SerialName("card_id") val cardId: String = "",
    @SerialName("card_title") val cardTitle: String? = null,
    @SerialName("started_at") val startedAt: String = "",
    @SerialName("ended_at") val endedAt: String = "",
    @SerialName("planned_seconds") val plannedSeconds: Int = 0,
    @SerialName("focused_seconds") val focusedSeconds: Int = 0,
    val status: String = "completed",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class FocusSessionSegment(
    @SerialName("card_id") val cardId: String,
    @SerialName("card_title") val cardTitle: String,
    @SerialName("board_id") val boardId: String = "",
    @SerialName("board_name") val boardName: String? = null,
    @SerialName("board_theme_accent") val boardThemeAccent: String? = null,
    val archived: Boolean = false,
    @SerialName("focused_seconds") val focusedSeconds: Int,
)

@Serializable
data class FocusDayStat(
    val date: String,
    @SerialName("total_seconds") val totalSeconds: Int = 0,
    val segments: List<FocusSessionSegment> = emptyList(),
)

@Serializable
data class FocusCardStat(
    @SerialName("card_id") val cardId: String,
    @SerialName("card_title") val cardTitle: String,
    @SerialName("board_id") val boardId: String = "",
    @SerialName("board_name") val boardName: String? = null,
    @SerialName("board_theme_accent") val boardThemeAccent: String? = null,
    val archived: Boolean = false,
    @SerialName("focused_seconds") val focusedSeconds: Int,
    @SerialName("session_count") val sessionCount: Int = 0,
)

@Serializable
data class FocusCardItem(
    val id: String,
    @SerialName("board_id") val boardId: String,
    @SerialName("board_name") val boardName: String,
    @SerialName("board_theme_accent") val boardThemeAccent: String? = null,
    @SerialName("board_prefix_mode") val boardPrefixMode: String = "color",
    @SerialName("board_icon_kind") val boardIconKind: String? = null,
    @SerialName("board_icon_value") val boardIconValue: String? = null,
    @SerialName("lane_id") val laneId: String,
    @SerialName("lane_name") val laneName: String,
    @SerialName("lane_is_done") val laneIsDone: Boolean = false,
    val title: String,
    val position: String = "",
    @SerialName("due_at") val dueAt: String? = null,
    @SerialName("checklist_done") val checklistDone: Int = 0,
    @SerialName("checklist_total") val checklistTotal: Int = 0,
    @SerialName("past_focused_seconds") val pastFocusedSeconds: Int = 0,
    @SerialName("last_focused_at") val lastFocusedAt: String? = null,
)

@Serializable
data class FocusBoardStat(
    @SerialName("board_id") val boardId: String,
    @SerialName("board_name") val boardName: String,
    @SerialName("board_theme_accent") val boardThemeAccent: String? = null,
    @SerialName("focused_seconds") val focusedSeconds: Int = 0,
    @SerialName("session_count") val sessionCount: Int = 0,
)

@Serializable
data class FocusHeatmapDay(
    val date: String,
    @SerialName("total_seconds") val totalSeconds: Int = 0,
    @SerialName("session_count") val sessionCount: Int = 0,
)

@Serializable
data class FocusDailyOutcome(
    val date: String,
    @SerialName("focused_seconds") val focusedSeconds: Int = 0,
    @SerialName("completed_cards") val completedCards: Int = 0,
)

@Serializable
data class FocusSummary(
    @SerialName("today_seconds") val todaySeconds: Int = 0,
    @SerialName("period_total_seconds") val periodTotalSeconds: Int = 0,
    @SerialName("session_count") val sessionCount: Int = 0,
    @SerialName("top_card_id") val topCardId: String? = null,
    @SerialName("top_card_title") val topCardTitle: String? = null,
    @SerialName("previous_period_seconds") val previousPeriodSeconds: Int = 0,
    @SerialName("previous_session_count") val previousSessionCount: Int = 0,
    @SerialName("completed_cards_count") val completedCardsCount: Int = 0,
)

@Serializable
data class FocusStats(
    val from: String = "",
    val to: String = "",
    @SerialName("tz_offset_minutes") val tzOffsetMinutes: Int = 0,
    val days: List<FocusDayStat> = emptyList(),
    val cards: List<FocusCardStat> = emptyList(),
    val boards: List<FocusBoardStat> = emptyList(),
    @SerialName("hourly_seconds") val hourlySeconds: List<Int> = emptyList(),
    @SerialName("heatmap_year") val heatmapYear: Int? = null,
    @SerialName("heatmap_days") val heatmapDays: List<FocusHeatmapDay> = emptyList(),
    @SerialName("active_days") val activeDays: Int = 0,
    @SerialName("current_streak_days") val currentStreakDays: Int = 0,
    @SerialName("max_streak_days") val maxStreakDays: Int = 0,
    @SerialName("total_sessions") val totalSessions: Int = 0,
    @SerialName("available_years") val availableYears: List<Int> = emptyList(),
    val outcomes: List<FocusDailyOutcome> = emptyList(),
    val summary: FocusSummary = FocusSummary(),
)

@Serializable
data class BoardChanges(
    @SerialName("sync_rev") val syncRev: Long = 0,
    @SerialName("resync_required") val resyncRequired: Boolean = false,
    val board: Board? = null,
    val lanes: List<Lane> = emptyList(),
    val cards: List<CardView> = emptyList(),
    @SerialName("checklist_items") val checklistItems: List<ChecklistItem> = emptyList(),
    val tags: List<Tag> = emptyList(),
    @SerialName("deleted_ids") val deletedIds: List<String> = emptyList(),
)

@Serializable
data class TelemetryErrorEvent(
    val platform: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("os_version") val osVersion: String = "",
    val severity: String,
    @SerialName("error_code") val errorCode: String = "",
    val tag: String = "",
    val message: String = "",
    @SerialName("stack_top") val stackTop: String = "",
    @SerialName("request_id") val requestId: String = "",
    val fingerprint: String = "",
    @SerialName("occurred_at_utc") val occurredAtUtc: String,
)

@Serializable
data class TelemetryErrorsRequest(
    val events: List<TelemetryErrorEvent> = emptyList(),
)

@Serializable
data class FeedbackRequest(
    val category: String = "other",
    val message: String = "",
    @SerialName("include_diagnostics") val includeDiagnostics: Boolean = false,
    val diagnostics: String = "",
)

object FocusValidation {
    const val MIN_FOCUSED_SECONDS = 60
    const val MAX_FOCUSED_SECONDS = 86_400
    val STATUSES = setOf("completed", "stopped")

    fun validateStatus(status: String): String {
        val s = status.trim().lowercase()
        if (s !in STATUSES) throw KntException("validation_error", "status must be completed or stopped")
        return s
    }

    fun validateSession(
        plannedSeconds: Int,
        focusedSeconds: Int,
        status: String,
        startedAt: String,
        endedAt: String,
    ) {
        Validation.focusSeconds(plannedSeconds)
        if (focusedSeconds < MIN_FOCUSED_SECONDS || focusedSeconds > MAX_FOCUSED_SECONDS) {
            throw KntException("validation_error", "focused_seconds must be between 60 and 86400")
        }
        validateStatus(status)
        val start = try {
            UtcTime.parseUtcIsoEpochSecs(startedAt)
        } catch (_: KntException) {
            throw KntException("validation_error", "started_at must be strict UTC ISO-8601")
        }
        val end = try {
            UtcTime.parseUtcIsoEpochSecs(endedAt)
        } catch (_: KntException) {
            throw KntException("validation_error", "ended_at must be strict UTC ISO-8601")
        }
        if (end < start) throw KntException("validation_error", "ended_at must not be before started_at")
    }
}
