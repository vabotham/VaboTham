@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.web

internal fun jsHideSplash(): Unit = js("window.VaboWeb.hideSplash()")

internal fun jsAppBaseUrl(): String = js("window.VaboWeb.appUrl()")

internal fun jsBrowserLanguage(): String = js("window.VaboWeb.language()")

internal fun jsGetPref(key: String): String? = js("window.VaboWeb.getPref(key)")

internal fun jsSetPref(key: String, value: String): Unit = js("window.VaboWeb.setPref(key, value)")

internal fun jsRemovePref(key: String): Unit = js("window.VaboWeb.removePref(key)")

internal fun jsIsAuthStarted(): Boolean = js("Boolean(window.VaboWeb && window.VaboWeb.isAuthStarted && window.VaboWeb.isAuthStarted())")

internal fun jsInitAuth(
    publishableKey: String,
    appUrl: String,
    onState: (String, String, String) -> Unit,
    onError: (String) -> Unit,
): Unit = js("window.VaboWeb.initAuth(publishableKey, appUrl, onState, onError)")

internal fun jsBeginSignIn(): Unit = js("window.VaboWeb.beginSignIn()")

internal fun jsSignOut(): Unit = js("window.VaboWeb.signOut()")

internal fun jsGetToken(forceRefresh: Boolean, onToken: (String) -> Unit): Unit =
    js("window.VaboWeb.getToken(forceRefresh, onToken)")

internal fun jsInstallResumeHook(onResume: () -> Unit): Unit =
    js("window.VaboWeb.onResume(onResume)")

internal fun jsSetPublicChrome(visible: Boolean): Unit =
    js("window.VaboWeb.setPublicChrome(visible)")

internal fun jsSetPublicTheme(dark: Boolean): Unit =
    js("window.VaboWeb.setPublicTheme(dark)")

internal fun jsInstallThemeToggle(onToggle: () -> Unit): Unit =
    js("window.VaboWeb.onThemeToggle(onToggle)")

internal fun jsSetDocumentTitle(title: String): Unit = js("window.VaboWeb.setTitle(title)")

internal fun jsNotify(title: String, body: String, allowPrompt: Boolean, tag: String): Boolean =
    js("window.VaboWeb.notify(title, body, allowPrompt, tag)")

internal fun jsNotificationPermissionGranted(): Boolean =
    js("window.VaboWeb.notificationPermission() === 'granted'")

internal fun jsRequestNotificationPermission(onResult: (Boolean) -> Unit): Unit =
    js("window.VaboWeb.requestNotificationPermission(onResult)")

internal fun jsNotifyWithResult(
    title: String,
    body: String,
    allowPrompt: Boolean,
    tag: String,
    onResult: (Boolean) -> Unit,
): Unit = js("window.VaboWeb.notifyWithResult(title, body, allowPrompt, tag, onResult)")

internal fun jsOpenExternal(url: String): Unit = js("window.VaboWeb.openExternal(url)")

internal fun jsPickFile(maxBytes: Int, onPicked: (String, String) -> Unit): Unit =
    js("window.VaboWeb.pickFile(maxBytes, onPicked)")

internal fun jsDownloadTextFile(fileName: String, mimeType: String, content: String): Boolean =
    js("window.VaboWeb.downloadTextFile(fileName, mimeType, content)")

internal fun jsOpenSse(
    url: String,
    token: String,
    clientPlatform: String,
    appVersion: String,
    acceptLanguage: String,
    onStatus: (Int) -> Unit,
    onLine: (String) -> Unit,
    onEnd: (Boolean) -> Unit,
): Int = js("window.VaboWeb.openSse(url, token, clientPlatform, appVersion, acceptLanguage, onStatus, onLine, onEnd)")

internal fun jsCancelSse(id: Int): Unit = js("window.VaboWeb.cancelSse(id)")
