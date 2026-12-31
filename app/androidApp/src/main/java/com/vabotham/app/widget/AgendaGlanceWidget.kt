package com.vabotham.app.widget

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider as DayNightColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as GlanceColorProvider
import com.vabotham.app.MainActivity
import com.vabotham.app.R
import com.vabotham.core.FocusState
import com.vabotham.core.FocusTimerMachine

/**
 * Responsive Jetpack Glance home screen widget reading strictly from WidgetSnapshotStore
 * (zero network I/O in provideGlance). Supports compact (2x2) and expanded (4x2/4x3) layouts.
 */
class AgendaGlanceWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, MEDIUM_SIZE, LARGE_SIZE),
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetSnapshotStore.read(context)
        provideContent {
            WidgetContent(snapshot)
        }
    }

    companion object {
        val COMPACT_SIZE = DpSize(120.dp, 120.dp)
        val MEDIUM_SIZE = DpSize(240.dp, 120.dp)
        val LARGE_SIZE = DpSize(240.dp, 200.dp)
    }
}

private fun mainIntent(context: Context, action: String, boardId: String? = null, cardId: String? = null): Intent =
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(WidgetDeepLink.EXTRA_WIDGET_ACTION, action)
        if (!boardId.isNullOrEmpty()) putExtra(WidgetDeepLink.EXTRA_WIDGET_BOARD_ID, boardId)
        if (!cardId.isNullOrEmpty()) putExtra(WidgetDeepLink.EXTRA_WIDGET_CARD_ID, cardId)
    }

private fun parseAccentColor(hex: String): Color = try {
    Color(AndroidColor.parseColor(hex))
} catch (_: Exception) {
    Color(0xFF6366F1)
}

@Composable
private fun WidgetContent(snapshot: WidgetSnapshot) {
    val context = LocalContext.current
    val surface = DayNightColorProvider(day = Color(0xFFF5F7FA), night = Color(0xFF12151C))
    val textPrimary = DayNightColorProvider(day = Color(0xFF111827), night = Color(0xFFF0F2F8))
    val textSecondary = DayNightColorProvider(day = Color(0xFF4B5563), night = Color(0xFFA1A8B8))
    val accent = DayNightColorProvider(day = Color(0xFF6366F1), night = Color(0xFF6366F1))
    val accentText = DayNightColorProvider(day = Color(0xFF4F46E5), night = Color(0xFFA5B4FC))
    val accentSoft = DayNightColorProvider(day = Color(0xFFEEF2FF), night = Color(0xFF22254A))
    val danger = DayNightColorProvider(day = Color(0xFFDC2626), night = Color(0xFFDC2626))
    val cardBg = DayNightColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF171B24))

    if (!snapshot.signedIn) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(surface)
                .cornerRadius(16.dp)
                .clickable(actionStartActivity(Intent(context, MainActivity::class.java)))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = context.getString(R.string.app_name),
                style = TextStyle(color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold),
            )
            Spacer(GlanceModifier.height(6.dp))
            Text(
                text = context.getString(R.string.widget_sign_in),
                style = TextStyle(color = textSecondary, fontSize = 12.sp),
                maxLines = 2,
            )
        }
        return
    }

    val isExpanded = LocalSize.current.width >= 220.dp
    if (isExpanded) {
        ExpandedWidget(snapshot, context, surface, cardBg, textPrimary, textSecondary, accent, accentText, accentSoft, danger)
    } else {
        CompactWidget(snapshot, context, surface, textPrimary, textSecondary, accent, accentText, accentSoft, danger)
    }
}

@Composable
private fun CompactWidget(
    snapshot: WidgetSnapshot,
    context: Context,
    surface: GlanceColorProvider,
    textPrimary: GlanceColorProvider,
    textSecondary: GlanceColorProvider,
    accent: GlanceColorProvider,
    accentText: GlanceColorProvider,
    accentSoft: GlanceColorProvider,
    danger: GlanceColorProvider,
) {
    val badgeBg = if (snapshot.overdueCount > 0) danger else accent
    val badgeLabel = if (snapshot.totalDue > 99) "99+" else snapshot.totalDue.toString()
    val first = snapshot.items.firstOrNull()

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(surface)
            .cornerRadius(16.dp)
            .clickable(actionStartActivity(mainIntent(context, WidgetDeepLink.ACTION_OPEN_AGENDA)))
            .padding(12.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .background(badgeBg)
                    .cornerRadius(999.dp)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = badgeLabel,
                    style = TextStyle(color = DayNightColorProvider(Color.White, Color.White), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            Box(
                modifier = GlanceModifier
                    .size(28.dp)
                    .background(accent)
                    .cornerRadius(999.dp)
                    .clickable(actionStartActivity(mainIntent(context, WidgetDeepLink.ACTION_QUICK_ADD))),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_add),
                    contentDescription = context.getString(R.string.widget_add_card),
                    modifier = GlanceModifier.size(16.dp),
                )
            }
        }
        Spacer(GlanceModifier.height(8.dp))
        if (first != null) {
            Text(
                text = first.title,
                style = TextStyle(color = textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                maxLines = 2,
                modifier = GlanceModifier.clickable(
                    actionStartActivity(mainIntent(context, WidgetDeepLink.ACTION_OPEN_CARD, first.boardId, first.cardId)),
                ),
            )
            Spacer(GlanceModifier.height(2.dp))
            Text(
                text = if (first.overdue) "${context.getString(R.string.widget_overdue)} · ${first.timeLabel}" else first.timeLabel,
                style = TextStyle(color = if (first.overdue) danger else textSecondary, fontSize = 11.sp),
                maxLines = 1,
            )
        } else {
            Text(
                text = context.getString(R.string.widget_empty),
                style = TextStyle(color = textSecondary, fontSize = 12.sp),
                maxLines = 2,
            )
        }
        Spacer(GlanceModifier.defaultWeight())
        if (snapshot.hasActiveFocus) {
            val focusText = if (snapshot.focusState == FocusState.Running) {
                context.getString(R.string.widget_focus_label, FocusTimerMachine.formatMmSs(snapshot.focusRemainingSeconds))
            } else {
                context.getString(R.string.widget_focus_paused)
            }
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(accentSoft)
                    .cornerRadius(8.dp)
                    .clickable(actionStartActivity(mainIntent(context, WidgetDeepLink.ACTION_OPEN_FOCUS)))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = focusText,
                    style = TextStyle(color = accentText, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ExpandedWidget(
    snapshot: WidgetSnapshot,
    context: Context,
    surface: GlanceColorProvider,
    cardBg: GlanceColorProvider,
    textPrimary: GlanceColorProvider,
    textSecondary: GlanceColorProvider,
    accent: GlanceColorProvider,
    accentText: GlanceColorProvider,
    accentSoft: GlanceColorProvider,
    danger: GlanceColorProvider,
) {
    val badgeBg = if (snapshot.overdueCount > 0) danger else accent
    val badgeLabel = if (snapshot.totalDue > 99) "99+" else snapshot.totalDue.toString()

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(surface)
            .cornerRadius(16.dp)
            .padding(12.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity(mainIntent(context, WidgetDeepLink.ACTION_OPEN_AGENDA))),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = context.getString(R.string.widget_agenda_title),
                    style = TextStyle(color = textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.width(6.dp))
                Box(
                    modifier = GlanceModifier
                        .background(badgeBg)
                        .cornerRadius(999.dp)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        style = TextStyle(color = DayNightColorProvider(Color.White, Color.White), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    )
                }
            }
            Box(
                modifier = GlanceModifier
                    .size(28.dp)
                    .background(accentSoft)
                    .cornerRadius(999.dp)
                    .clickable(actionRunCallback<RefreshWidgetActionCallback>()),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_refresh),
                    contentDescription = context.getString(R.string.widget_refresh),
                    colorFilter = ColorFilter.tint(accentText),
                    modifier = GlanceModifier.size(16.dp),
                )
            }
            Spacer(GlanceModifier.width(6.dp))
            Box(
                modifier = GlanceModifier
                    .size(28.dp)
                    .background(accent)
                    .cornerRadius(999.dp)
                    .clickable(actionStartActivity(mainIntent(context, WidgetDeepLink.ACTION_QUICK_ADD))),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_add),
                    contentDescription = context.getString(R.string.widget_add_card),
                    modifier = GlanceModifier.size(16.dp),
                )
            }
        }
        if (snapshot.hasActiveFocus) {
            Spacer(GlanceModifier.height(6.dp))
            val focusText = if (snapshot.focusState == FocusState.Running) {
                context.getString(R.string.widget_focus_label, FocusTimerMachine.formatMmSs(snapshot.focusRemainingSeconds))
            } else {
                context.getString(R.string.widget_focus_paused)
            }
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(accentSoft)
                    .cornerRadius(10.dp)
                    .clickable(actionStartActivity(mainIntent(context, WidgetDeepLink.ACTION_OPEN_FOCUS)))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = focusText,
                    style = TextStyle(color = accentText, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                snapshot.focusCardTitle?.let { title ->
                    Spacer(GlanceModifier.width(6.dp))
                    Text(
                        text = title,
                        style = TextStyle(color = textPrimary, fontSize = 11.sp),
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(GlanceModifier.height(8.dp))
        if (snapshot.items.isEmpty()) {
            Box(
                modifier = GlanceModifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = context.getString(R.string.widget_empty),
                    style = TextStyle(color = textSecondary, fontSize = 12.sp),
                )
            }
        } else {
            LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                items(snapshot.items) { item ->
                    Column(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 4.dp)) {
                        Row(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .background(cardBg)
                                .cornerRadius(10.dp)
                                .clickable(
                                    actionStartActivity(mainIntent(context, WidgetDeepLink.ACTION_OPEN_CARD, item.boardId, item.cardId)),
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = GlanceModifier
                                    .size(8.dp)
                                    .background(parseAccentColor(item.accentHex))
                                    .cornerRadius(999.dp),
                            ) {}
                            Spacer(GlanceModifier.width(8.dp))
                            Text(
                                text = item.title,
                                style = TextStyle(color = textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                modifier = GlanceModifier.defaultWeight(),
                            )
                            Spacer(GlanceModifier.width(6.dp))
                            Text(
                                text = item.timeLabel,
                                style = TextStyle(color = if (item.overdue) danger else textSecondary, fontSize = 10.sp),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

class RefreshWidgetActionCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        AgendaWidgetWorker.enqueueImmediate(context)
    }
}
