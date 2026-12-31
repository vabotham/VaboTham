package com.vabotham.app.alerts

import android.content.Context
import com.vabotham.app.AndroidLocaleManager
import com.vabotham.shared.i18n.AppNotificationCopy
import com.vabotham.shared.i18n.NotificationCopyResult
import com.vabotham.shared.i18n.loadAppNotificationCopyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.Locale

/** Caches locale-resolved notification copy for Android receivers/services outside Compose. */
internal object NotificationCopyProvider {
    private var locale: Locale? = null
    private var cached: AppNotificationCopy? = null

    @Synchronized
    fun load(context: Context): AppNotificationCopy? {
        AndroidLocaleManager.applyBackgroundLocale(context.applicationContext)
        val current = Locale.getDefault()
        cached?.takeIf { locale == current }?.let { return it }
        val result = runBlocking(Dispatchers.IO) { loadAppNotificationCopyResult() }
        if (result is NotificationCopyResult.Loaded) {
            locale = current
            cached = result.copy
            return result.copy
        }
        return null
    }
}
