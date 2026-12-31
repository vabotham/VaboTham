package com.vabotham.app

import android.app.Application
import android.content.res.Configuration
import com.clerk.api.Clerk
import com.vabotham.app.alerts.ReminderScheduler
import com.vabotham.shared.diagnostics.ClientDiagnostics
import com.vabotham.shared.platform.AndroidConsentPrefs

class VaboThamApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidConsentPrefs.migrateLegacyConsent(this)
        AndroidNotificationRequests.init(this)
        AndroidLocaleManager.applyBackgroundLocale(this)
        AndroidGraph.init(this)
        ClientDiagnostics.init(BuildConfig.VERSION_NAME)
        ClientDiagnostics.installUncaughtHandlers()
        Clerk.initialize(
            context = this,
            publishableKey = BuildConfig.CLERK_PUBLISHABLE_KEY,
        )
        ReminderScheduler.ensureChannels(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AndroidLocaleManager.applyBackgroundLocale(this)
    }
}
