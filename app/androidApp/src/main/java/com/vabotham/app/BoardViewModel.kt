package com.vabotham.app

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vabotham.app.alerts.FocusStopAction
import com.vabotham.app.alerts.FocusTimerService
import com.vabotham.app.alerts.ReminderScheduler
import com.vabotham.app.alerts.focusStopAction
import com.vabotham.app.widget.WidgetSnapshotBuilder
import com.vabotham.app.widget.WidgetSnapshotStore
import com.vabotham.shared.data.AuthState
import com.vabotham.shared.state.BoardController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/** Keeps the shared BoardController alive across configuration changes and wires Android broadcasts. */
@OptIn(FlowPreview::class)
class BoardViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val platformHooks = AndroidPlatformHooks(appContext)
    val controller: BoardController = BoardController(
        repo = AndroidGraph.repository,
        hooks = platformHooks,
    )

    private val remindersChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ReminderScheduler.ACTION_REMINDERS_CHANGED) {
                controller.refreshReminders()
            }
        }
    }

    private val focusStoppedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ReminderScheduler.ACTION_FOCUS_STOPPED) {
                platformHooks.onFocusServiceStopped()
                if (intent.getBooleanExtra(FocusTimerService.EXTRA_FOCUS_DETACHED, false)) return
                val completed = intent.getBooleanExtra(FocusTimerService.EXTRA_FOCUS_COMPLETED, false)
                val notified = intent.getBooleanExtra(FocusTimerService.EXTRA_COMPLETION_NOTIFIED, false)
                when {
                    completed && notified -> controller.completeFocusFromService()
                    focusStopAction(completed, notified) == FocusStopAction.Reset -> controller.resetFocus()
                    else -> Unit
                }
            }
        }
    }

    init {
        ContextCompat.registerReceiver(
            appContext,
            remindersChangedReceiver,
            IntentFilter(ReminderScheduler.ACTION_REMINDERS_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        ContextCompat.registerReceiver(
            appContext,
            focusStoppedReceiver,
            IntentFilter(ReminderScheduler.ACTION_FOCUS_STOPPED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        viewModelScope.launch(Dispatchers.IO) {
            var lastUserId: String? = null
            AndroidGraph.auth.state.collect { auth ->
                when (auth) {
                    AuthState.SignedOut -> {
                        lastUserId = null
                        WidgetSnapshotStore.clearForSignOut(appContext)
                    }
                    is AuthState.SignedIn -> {
                        if (lastUserId != null && lastUserId != auth.userId) {
                            WidgetSnapshotStore.clearForSignOut(appContext)
                        }
                        lastUserId = auth.userId
                    }
                    else -> Unit
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            combine(AndroidGraph.auth.state, controller.state) { auth, ui ->
                auth to ui
            }
                .debounce(250L)
                .collectLatest { (auth, ui) ->
                    if (auth is AuthState.SignedIn && ui.agenda != null) {
                        val snap = WidgetSnapshotBuilder.fromAgenda(
                            userId = auth.userId,
                            agenda = ui.agenda,
                            focusState = ui.focus.state,
                            focusRemainingSeconds = ui.focus.remainingSeconds,
                            focusCardTitle = ui.focus.cardTitle,
                        )
                        WidgetSnapshotStore.pushUpdate(appContext, snap)
                    }
                }
        }
    }

    override fun onCleared() {
        try {
            appContext.unregisterReceiver(remindersChangedReceiver)
        } catch (_: IllegalArgumentException) {
        }
        try {
            appContext.unregisterReceiver(focusStoppedReceiver)
        } catch (_: IllegalArgumentException) {
        }
        controller.close()
        super.onCleared()
    }
}
