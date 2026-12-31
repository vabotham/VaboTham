package com.vabotham.app.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver

class AgendaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AgendaGlanceWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        AgendaWidgetWorker.schedulePeriodic(context)
        AgendaWidgetWorker.enqueueImmediate(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        AgendaWidgetWorker.cancelPeriodic(context)
    }
}
