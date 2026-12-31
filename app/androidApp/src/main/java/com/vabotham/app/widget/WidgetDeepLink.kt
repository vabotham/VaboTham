package com.vabotham.app.widget

import android.content.Intent

internal object WidgetDeepLink {
    const val EXTRA_WIDGET_ACTION = "com.vabotham.app.WIDGET_ACTION"
    const val EXTRA_WIDGET_BOARD_ID = "com.vabotham.app.WIDGET_BOARD_ID"
    const val EXTRA_WIDGET_CARD_ID = "com.vabotham.app.WIDGET_CARD_ID"

    const val ACTION_OPEN_AGENDA = "open_agenda"
    const val ACTION_OPEN_FOCUS = "open_focus"
    const val ACTION_QUICK_ADD = "quick_add"
    const val ACTION_OPEN_CARD = "open_card"

    sealed interface Target {
        data object OpenAgenda : Target
        data object OpenFocus : Target
        data object QuickAdd : Target
        data class OpenCard(val boardId: String?, val cardId: String) : Target
    }

    fun parse(intent: Intent?): Target? {
        val action = intent?.getStringExtra(EXTRA_WIDGET_ACTION)?.takeIf { it.isNotEmpty() } ?: return null
        return when (action) {
            ACTION_OPEN_AGENDA -> Target.OpenAgenda
            ACTION_OPEN_FOCUS -> Target.OpenFocus
            ACTION_QUICK_ADD -> Target.QuickAdd
            ACTION_OPEN_CARD -> {
                val cardId = intent.getStringExtra(EXTRA_WIDGET_CARD_ID)?.takeIf { it.isNotEmpty() } ?: return null
                val boardId = intent.getStringExtra(EXTRA_WIDGET_BOARD_ID)?.takeIf { it.isNotEmpty() }
                Target.OpenCard(boardId = boardId, cardId = cardId)
            }
            else -> null
        }
    }

    fun clearExtras(intent: Intent?) {
        intent?.removeExtra(EXTRA_WIDGET_ACTION)
        intent?.removeExtra(EXTRA_WIDGET_BOARD_ID)
        intent?.removeExtra(EXTRA_WIDGET_CARD_ID)
    }
}
