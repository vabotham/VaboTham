package com.vabotham.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vabotham.app.AndroidGraph
import com.vabotham.core.FocusState
import com.vabotham.shared.data.AuthState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class AgendaWidgetWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val authState = withTimeoutOrNull(5_000L) {
            AndroidGraph.auth.state.first { it !is AuthState.Loading }
        } ?: return Result.retry()

        if (authState !is AuthState.SignedIn) {
            WidgetSnapshotStore.clearForSignOut(applicationContext)
            return Result.success()
        }
        val expectedUserId = authState.userId
        val current = WidgetSnapshotStore.read(applicationContext)
        val sameUser = current.signedIn && current.userId == expectedUserId
        val token = try {
            AndroidGraph.auth.getToken(forceRefresh = false, staleToken = null)
        } catch (_: Throwable) {
            null
        }
        if (token.isNullOrBlank()) {
            return Result.retry()
        }
        return try {
            val tzOffset = ZoneId.systemDefault().rules.getOffset(Instant.now()).totalSeconds / 60
            val agenda = AndroidGraph.repository.getAgenda(tzOffsetMinutes = tzOffset)
            // Re-verify active session after suspending network call so sign-out/account-switch never leaks stale data (DEV-S4).
            val afterAuth = AndroidGraph.auth.state.value
            if (afterAuth !is AuthState.SignedIn || afterAuth.userId != expectedUserId) {
                if (afterAuth !is AuthState.SignedIn) {
                    WidgetSnapshotStore.clearForSignOut(applicationContext)
                }
                return Result.success()
            }
            val updated = WidgetSnapshotBuilder.fromAgenda(
                userId = expectedUserId,
                agenda = agenda,
                focusState = if (sameUser) current.focusState else FocusState.Idle,
                focusRemainingSeconds = if (sameUser) current.focusRemainingSeconds else 0,
                focusCardTitle = if (sameUser) current.focusCardTitle else null,
            )
            WidgetSnapshotStore.writeIfChanged(applicationContext, updated)
            AgendaGlanceWidget().updateAll(applicationContext)
            Result.success()
        } catch (_: Throwable) {
            AgendaGlanceWidget().updateAll(applicationContext)
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "knt_agenda_widget_periodic"
        private const val IMMEDIATE_WORK_NAME = "knt_agenda_widget_refresh"

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<AgendaWidgetWorker>(30, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun enqueueImmediate(context: Context) {
            val request = OneTimeWorkRequestBuilder<AgendaWidgetWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        fun cancelPeriodic(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
        }
    }
}
