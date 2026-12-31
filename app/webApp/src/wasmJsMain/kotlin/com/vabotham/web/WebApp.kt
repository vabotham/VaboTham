package com.vabotham.web

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vabotham.core.FocusState
import com.vabotham.core.FocusTimerMachine
import com.vabotham.shared.data.AuthState
import com.vabotham.shared.i18n.SupportedLocales
import com.vabotham.shared.i18n.rememberAppNotificationCopy
import com.vabotham.shared.platform.LocalPlatformActions
import com.vabotham.shared.platform.PlatformActions
import com.vabotham.shared.platform.bindAppConsentOwner
import com.vabotham.shared.state.BoardController
import com.vabotham.shared.state.ThemeMode
import com.vabotham.shared.ui.screens.DesktopWorkspaceScreen
import com.vabotham.shared.ui.screens.MobileWorkspaceScreen
import com.vabotham.shared.ui.screens.OnboardingScreen
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.ProvideWebResourceEnvironment
import com.vabotham.shared.ui.theme.VaboThamTheme
import kotlinx.coroutines.launch

@Composable
internal fun WebApp(
    auth: WebClerkAuth,
    controller: BoardController,
    hooks: WebPlatformHooks,
    prefs: WebPrefs,
    actions: PlatformActions,
    initialLanguageTag: String?,
    systemLanguageTag: String,
) {
    val scope = rememberCoroutineScope()
    var themeMode by remember { mutableStateOf(prefs.loadThemeMode()) }
    var languageTag by remember { mutableStateOf(initialLanguageTag) }
    val systemDark = isSystemInDarkTheme()
    val isDark = themeMode.isDark(systemDark)
    val effectiveLanguage = languageTag ?: systemLanguageTag

    val authState by auth.state.collectAsState()
    val authError by auth.errorMessage.collectAsState()

    LaunchedEffect(effectiveLanguage) {
        activeWebLanguageTag = effectiveLanguage
    }
    LaunchedEffect(Unit) {
        try {
            jsHideSplash()
        } catch (_: Throwable) {
        }
        auth.restoreSession()
    }
    FocusTitleEffect(controller)
    LaunchedEffect(controller) {
        try {
            jsInstallResumeHook { controller.refreshOnFocus() }
        } catch (_: Throwable) {
        }
    }
    DisposableEffect(controller) {
        onDispose { controller.close() }
    }
    LaunchedEffect(authState) {
        when (val state = authState) {
            is AuthState.SignedIn -> {
                bindAppConsentOwner(state.userId)
                controller.bindSession(state.userId, state.email)
            }
            AuthState.SignedOut -> controller.onSignedOut()
            else -> Unit
        }
    }

    fun selectThemeMode(mode: ThemeMode) {
        themeMode = mode
        prefs.saveThemeMode(mode)
    }
    fun selectLanguage(tag: String?) {
        val normalized = tag?.takeIf { SupportedLocales.contains(it) }
        languageTag = normalized
        activeWebLanguageTag = normalized ?: systemLanguageTag
        prefs.saveLanguageTag(normalized)
    }
    val toggleTheme: () -> Unit = { selectThemeMode(if (isDark) ThemeMode.Light else ThemeMode.Dark) }
    val showPublicChrome = authState is AuthState.SignedOut || authState is AuthState.SigningIn
    LaunchedEffect(isDark) {
        try {
            jsSetPublicTheme(isDark)
            jsInstallThemeToggle(toggleTheme)
        } catch (_: Throwable) {
        }
    }
    LaunchedEffect(showPublicChrome) {
        try {
            jsSetPublicChrome(showPublicChrome)
        } catch (_: Throwable) {
        }
    }
    val signOut: () -> Unit = fun() {
        controller.onSignedOut()
        scope.launch { auth.signOut() }
    }

    CompositionLocalProvider(LocalPlatformActions provides actions) {
        ProvideWebResourceEnvironment(effectiveLanguage) {
            val notificationCopy = rememberAppNotificationCopy()
            LaunchedEffect(notificationCopy) {
                hooks.updateCopy(notificationCopy)
            }
            VaboThamTheme(darkTheme = isDark) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val wideLayout = maxWidth >= 840.dp
                    val c = KntTheme.colors
                    when (val state = authState) {
                        AuthState.Loading -> Box(
                            modifier = Modifier.fillMaxSize().background(c.bg),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = c.accent)
                        }

                        AuthState.SignedOut, AuthState.SigningIn -> OnboardingScreen(
                            onSignInClick = { auth.beginSignIn() },
                            onToggleTheme = toggleTheme,
                            errorMessage = authError,
                            signingIn = state == AuthState.SigningIn,
                            showThemeToggle = false,
                        )

                        is AuthState.SignedIn -> if (wideLayout) {
                            DesktopWorkspaceScreen(
                                controller = controller,
                                userEmail = state.email,
                                accountPortalUrl = WebBuildConfig.ACCOUNT_PORTAL_URL,
                                appVersion = WebBuildConfig.APP_VERSION,
                                isDark = isDark,
                                onToggleTheme = toggleTheme,
                                selectedLanguageTag = languageTag,
                                onSelectLanguage = ::selectLanguage,
                                themeMode = themeMode,
                                onSelectThemeMode = ::selectThemeMode,
                                onSignOut = signOut,
                                keepInTrayEnabled = null,
                                trayAvailable = false,
                                onToggleKeepInTray = null,
                            )
                        } else {
                            MobileWorkspaceScreen(
                                controller = controller,
                                userEmail = state.email,
                                accountPortalUrl = WebBuildConfig.ACCOUNT_PORTAL_URL,
                                appVersion = WebBuildConfig.APP_VERSION,
                                isDark = isDark,
                                onToggleTheme = toggleTheme,
                                selectedLanguageTag = languageTag,
                                onSelectLanguage = ::selectLanguage,
                                themeMode = themeMode,
                                onSelectThemeMode = ::selectThemeMode,
                                onSignOut = signOut,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusTitleEffect(controller: BoardController) {
    val uiState by controller.state.collectAsState()
    val focus = uiState.focus
    LaunchedEffect(focus.state, focus.remainingSeconds) {
        try {
            if (focus.state == FocusState.Running || focus.state == FocusState.Paused) {
                jsSetDocumentTitle("${FocusTimerMachine.formatMmSs(focus.remainingSeconds)} · VaboTham")
            } else {
                jsSetDocumentTitle("")
            }
        } catch (_: Throwable) {
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            try {
                jsSetDocumentTitle("")
            } catch (_: Throwable) {
            }
        }
    }
}

private fun detectBrowserLanguage(): String {
    val raw = try {
        jsBrowserLanguage()
    } catch (_: Throwable) {
        "en"
    }
    return resolveWebLanguage(raw)
}

internal fun resolveWebLanguage(raw: String?): String {
    val normalized = raw?.trim()?.replace('_', '-').orEmpty()
    if (normalized.isEmpty()) return "en"
    SupportedLocales.all.firstOrNull { it.tag.equals(normalized, ignoreCase = true) }?.let { return it.tag }
    val base = normalized.substringBefore('-').lowercase()
    return SupportedLocales.all.firstOrNull { it.tag.substringBefore('-').lowercase() == base }?.tag ?: "en"
}

internal fun browserLanguageTag(): String = detectBrowserLanguage()
