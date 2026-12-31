package com.vabotham.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AgendaCard(
    val card: Card,
    @SerialName("board_name") val boardName: String = "",
    @SerialName("board_theme_accent") val boardThemeAccent: String? = null,
    @SerialName("board_prefix_mode") val boardPrefixMode: String = "color",
    @SerialName("board_icon_kind") val boardIconKind: String? = null,
    @SerialName("board_icon_value") val boardIconValue: String? = null,
    @SerialName("lane_name") val laneName: String = "",
    @SerialName("lane_is_done") val laneIsDone: Boolean = false,
    @SerialName("done_lane_id") val doneLaneId: String? = null,
    val tags: List<Tag> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
)

@Serializable
data class AgendaReminder(
    val reminder: Reminder,
    @SerialName("board_name") val boardName: String = "",
    @SerialName("board_theme_accent") val boardThemeAccent: String? = null,
    @SerialName("board_prefix_mode") val boardPrefixMode: String = "color",
    @SerialName("board_icon_kind") val boardIconKind: String? = null,
    @SerialName("board_icon_value") val boardIconValue: String? = null,
    @SerialName("lane_name") val laneName: String = "",
    @SerialName("card_due_at") val cardDueAt: String? = null,
)

@Serializable
data class AgendaResponse(
    val from: String = "",
    val to: String = "",
    @SerialName("tz_offset_minutes") val tzOffsetMinutes: Int = 0,
    @SerialName("overdue_count") val overdueCount: Int = 0,
    @SerialName("today_count") val todayCount: Int = 0,
    @SerialName("has_more") val hasMore: Boolean = false,
    val cards: List<AgendaCard> = emptyList(),
    val reminders: List<AgendaReminder> = emptyList(),
)
