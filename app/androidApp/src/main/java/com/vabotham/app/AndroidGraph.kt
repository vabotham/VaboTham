package com.vabotham.app

import android.content.Context
import com.vabotham.shared.data.RemoteApiClient

/** App-level dependency graph shared by Activity, ViewModels and background receivers. */
object AndroidGraph {
    lateinit var appContext: Context
        private set

    val auth: AndroidClerkAuth by lazy { AndroidClerkAuth() }
    val repository: RemoteApiClient by lazy {
        RemoteApiClient(
            BuildConfig.API_BASE_URL.trimEnd('/'),
            auth,
            clientPlatform = "android",
            appVersion = BuildConfig.VERSION_NAME,
            acceptLanguageProvider = {
                AndroidLocaleManager.storedLanguageTag(appContext) ?: AndroidLocaleManager.systemLocaleTag()
            },
        )
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        com.vabotham.shared.data.AndroidWorkspaceCache.init(appContext)
    }
}
