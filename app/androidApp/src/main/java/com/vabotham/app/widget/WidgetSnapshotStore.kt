package com.vabotham.app.widget

import android.annotation.SuppressLint
import android.content.Context
import androidx.glance.appwidget.updateAll
import com.vabotham.core.AgendaResponse
import com.vabotham.core.FocusState
import com.vabotham.core.VaboThamJson
import com.vabotham.core.UtcTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Serializable
internal data class WidgetAgendaItem(
    val key: String,
    @SerialName("card_id") val cardId: String,
    @SerialName("board_id") val boardId: String,
    val title: String,
    @SerialName("time_label") val timeLabel: String,
    @SerialName("accent_hex") val accentHex: String,
    val overdue: Boolean,
    @SerialName("sort_epoch") val sortEpochSec: Long,
)

@Serializable
internal data class WidgetSnapshot(
    @SerialName("signed_in") val signedIn: Boolean,
    @SerialName("user_id") val userId: String = "",
    @SerialName("overdue_count") val overdueCount: Int = 0,
    @SerialName("today_count") val todayCount: Int = 0,
    @SerialName("focus_title") val focusCardTitle: String? = null,
    @SerialName("focus_remaining") val focusRemainingSeconds: Int = 0,
    @SerialName("focus_deadline_epoch") val focusDeadlineEpochSec: Long? = null,
    @SerialName("focus_state") val focusState: FocusState = FocusState.Idle,
    val items: List<WidgetAgendaItem> = emptyList(),
    @SerialName("updated_at") val updatedAtEpochSec: Long = 0L,
) {
    val totalDue: Int get() = items.size.coerceAtLeast(maxOf(overdueCount, todayCount))
    val hasActiveFocus: Boolean get() = signedIn && (focusState == FocusState.Running || focusState == FocusState.Paused)

    /** Recomputes remaining seconds from deadline so backgrounded running timers stay accurate and expire cleanly. */
    fun resolvedAt(nowEpochSec: Long): WidgetSnapshot {
        if (focusState != FocusState.Running) return this
        val deadline = focusDeadlineEpochSec ?: return this
        val remaining = (deadline - nowEpochSec).toInt()
        return if (remaining <= 0) {
            copy(focusState = FocusState.Idle, focusRemainingSeconds = 0, focusDeadlineEpochSec = null, focusCardTitle = null)
        } else {
            copy(focusRemainingSeconds = remaining)
        }
    }

    /** Stable structural key so UI state updates only push Glance refreshes when widget data actually changes. */
    fun diffKey(): String = listOf(
        signedIn,
        userId,
        overdueCount,
        todayCount,
        focusState.name,
        if (hasActiveFocus) focusRemainingSeconds / 60 else -1,
        if (hasActiveFocus) focusCardTitle.orEmpty() else "",
        items.joinToString(";") { "${it.key}|${it.title}|${it.timeLabel}|${it.overdue}|${it.accentHex}" },
    ).joinToString("#")
}

internal object WidgetSnapshotBuilder {
    private const val MAX_ITEMS = 8
    private val TIME_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
    private val DATE_FMT = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())

    fun fromAgenda(
        userId: String,
        agenda: AgendaResponse?,
        focusState: FocusState,
        focusRemainingSeconds: Int,
        focusCardTitle: String?,
        nowEpochSec: Long = UtcTime.nowEpochSeconds(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): WidgetSnapshot {
        val today = Instant.ofEpochSecond(nowEpochSec).atZone(zoneId).toLocalDate()
        val endOfTodayEpoch = today.plusDays(1).atStartOfDay(zoneId).toEpochSecond()
        val byCardId = LinkedHashMap<String, WidgetAgendaItem>()

        fun consider(item: WidgetAgendaItem) {
            val prev = byCardId[item.cardId]
            if (prev == null ||
                (item.overdue && !prev.overdue) ||
                (item.overdue == prev.overdue && item.sortEpochSec < prev.sortEpochSec)
            ) {
                byCardId[item.cardId] = item
            }
        }

        if (agenda != null) {
            agenda.cards.forEach { ac ->
                if (ac.card.isTemplate || ac.card.isArchived || ac.laneIsDone) return@forEach
                val dueIso = ac.card.dueAt ?: return@forEach
                val epoch = UtcTime.parseUtcEpochSecs(dueIso) ?: return@forEach
                if (epoch >= endOfTodayEpoch) return@forEach
                val overdue = epoch < nowEpochSec
                val localDateTime = Instant.ofEpochSecond(epoch).atZone(zoneId).toLocalDateTime()
                val localDate = localDateTime.toLocalDate()
                val label = if (localDate == today) {
                    localDateTime.format(TIME_FMT)
                } else {
                    localDate.format(DATE_FMT)
                }
                consider(
                    WidgetAgendaItem(
                        key = "c:${ac.card.id}",
                        cardId = ac.card.id,
                        boardId = ac.card.boardId,
                        title = ac.card.title,
                        timeLabel = label,
                        accentHex = ac.boardThemeAccent?.takeIf { it.startsWith("#") } ?: "#6366F1",
                        overdue = overdue,
                        sortEpochSec = epoch,
                    ),
                )
            }
            agenda.reminders.forEach { ar ->
                if (ar.reminder.dismissedAt != null || ar.reminder.deletedAt != null) return@forEach
                val triggerIso = ar.reminder.snoozedUntil ?: ar.reminder.triggerAt
                val epoch = UtcTime.parseUtcEpochSecs(triggerIso) ?: return@forEach
                if (epoch >= endOfTodayEpoch) return@forEach
                val overdue = epoch < nowEpochSec
                val localDateTime = Instant.ofEpochSecond(epoch).atZone(zoneId).toLocalDateTime()
                val localDate = localDateTime.toLocalDate()
                val label = if (localDate == today) {
                    localDateTime.format(TIME_FMT)
                } else {
                    localDate.format(DATE_FMT)
                }
                val title = ar.reminder.cardTitle?.takeIf { it.isNotBlank() } ?: return@forEach
                val boardId = ar.reminder.boardId ?: return@forEach
                consider(
                    WidgetAgendaItem(
                        key = "r:${ar.reminder.id}",
                        cardId = ar.reminder.cardId,
                        boardId = boardId,
                        title = title,
                        timeLabel = label,
                        accentHex = ar.boardThemeAccent?.takeIf { it.startsWith("#") } ?: "#6366F1",
                        overdue = overdue,
                        sortEpochSec = epoch,
                    ),
                )
            }
        }

        val sorted = byCardId.values
            .sortedWith(compareByDescending<WidgetAgendaItem> { it.overdue }.thenBy { it.sortEpochSec })
            .take(MAX_ITEMS)

        val safeRemaining = focusRemainingSeconds.coerceAtLeast(0)
        val deadline = if (focusState == FocusState.Running && safeRemaining > 0) nowEpochSec + safeRemaining else null
        return WidgetSnapshot(
            signedIn = true,
            userId = userId,
            overdueCount = agenda?.overdueCount ?: 0,
            todayCount = agenda?.todayCount ?: 0,
            focusCardTitle = focusCardTitle?.takeIf { it.isNotBlank() },
            focusRemainingSeconds = safeRemaining,
            focusDeadlineEpochSec = deadline,
            focusState = focusState,
            items = sorted,
            updatedAtEpochSec = nowEpochSec,
        )
    }
}

internal object WidgetSnapshotCodec {
    fun encode(snapshot: WidgetSnapshot): String = VaboThamJson.encodeToString(snapshot)

    fun decode(raw: String?): WidgetSnapshot {
        if (raw.isNullOrBlank()) return WidgetSnapshot(signedIn = false)
        return try {
            val decoded = VaboThamJson.decodeFromString<WidgetSnapshot>(raw)
            if (!decoded.signedIn) WidgetSnapshot(signedIn = false) else decoded.copy(
                focusRemainingSeconds = decoded.focusRemainingSeconds.coerceAtLeast(0),
                items = decoded.items.filter { it.cardId.isNotBlank() && it.title.isNotBlank() },
            )
        } catch (_: Exception) {
            WidgetSnapshot(signedIn = false)
        }
    }
}

/** App-private SharedPreferences store backing AgendaGlanceWidget (zero network in provideGlance). */
internal object WidgetSnapshotStore {
    private const val PREFS_NAME = "knt_widget_snapshot"
    private const val KEY_SNAPSHOT = "snapshot_json"
    private const val KEY_LAST_DIFF = "last_diff_key"

    fun read(context: Context): WidgetSnapshot {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return WidgetSnapshotCodec.decode(prefs.getString(KEY_SNAPSHOT, null))
            .resolvedAt(UtcTime.nowEpochSeconds())
    }

    /** Writes snapshot and returns true when content changed enough to push a widget update. */
    fun writeIfChanged(context: Context, snapshot: WidgetSnapshot): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val diff = snapshot.diffKey()
        if (prefs.getString(KEY_LAST_DIFF, null) == diff) return false
        prefs.edit()
            .putString(KEY_SNAPSHOT, WidgetSnapshotCodec.encode(snapshot))
            .putString(KEY_LAST_DIFF, diff)
            .apply()
        return true
    }

    /** Immediate crash-safe wipe on sign-out or account switch (DEV-S4). */
    @SuppressLint("ApplySharedPref")
    suspend fun clearForSignOut(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        try {
            AgendaGlanceWidget().updateAll(context)
        } catch (_: Throwable) {
        }
    }

    suspend fun pushUpdate(context: Context, snapshot: WidgetSnapshot) {
        if (writeIfChanged(context, snapshot)) {
            try {
                AgendaGlanceWidget().updateAll(context)
            } catch (_: Throwable) {
            }
        }
    }
}
