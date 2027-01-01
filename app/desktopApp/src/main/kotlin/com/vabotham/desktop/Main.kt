package com.vabotham.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.vabotham.core.FocusState
import com.vabotham.shared.data.AuthState
import com.vabotham.shared.data.RemoteApiClient
import com.vabotham.shared.diagnostics.ClientDiagnostics
import com.vabotham.shared.i18n.SupportedLocales
import com.vabotham.shared.i18n.TrayCopy
import com.vabotham.shared.i18n.loadTrayCopy
import com.vabotham.shared.i18n.StartupWarningCopy
import com.vabotham.shared.i18n.loadInstanceUnresponsiveCopy
import com.vabotham.shared.platform.DesktopClerkAuth
import com.vabotham.shared.platform.DesktopConfig
import com.vabotham.shared.platform.DesktopNotifier
import com.vabotham.shared.platform.DesktopOs
import com.vabotham.shared.platform.DesktopPlatformActions
import com.vabotham.shared.platform.DesktopPlatformHooks
import com.vabotham.shared.platform.DesktopPrefs
import com.vabotham.shared.platform.LinuxDesktopNotifier
import com.vabotham.shared.platform.LocalPlatformActions
import com.vabotham.shared.platform.SingleInstance
import com.vabotham.shared.platform.SingleInstanceOutcome
import com.vabotham.shared.platform.UriRegistrationResult
import com.vabotham.shared.platform.appNotificationsEnabled
import com.vabotham.shared.platform.bindAppConsentOwner
import com.vabotham.shared.platform.defaultSecretStore
import com.vabotham.shared.state.BoardController
import com.vabotham.shared.state.ThemeMode
import com.vabotham.shared.ui.screens.DesktopWorkspaceScreen
import com.vabotham.shared.ui.screens.OnboardingScreen
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.VaboThamTheme
import com.vabotham.shared.ui.theme.ProvideDesktopResourceEnvironment
import com.vabotham.shared.ui.theme.desktopLocaleFontFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.awt.Dimension
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import kotlin.system.exitProcess

private fun showUnresponsiveInstanceWarning(os: DesktopOs) {
    try {
        val prefs = DesktopPrefs(os = os)
        val savedLanguage = prefs.loadLanguageTag()?.takeIf { SupportedLocales.contains(it) }
        if (savedLanguage != null) {
            Locale.setDefault(Locale.forLanguageTag(savedLanguage))
        }
    } catch (_: Exception) {
    }
    val copy = try {
        runBlocking { loadInstanceUnresponsiveCopy() }
    } catch (_: Exception) {
        StartupWarningCopy(
            title = "VaboTham",
            body = "VaboTham is already running but not responding. Close the existing VaboTham process and try again.",
        )
    }
    System.err.println("${copy.title}: ${copy.body}")
    if (GraphicsEnvironment.isHeadless()) return
    try {
        SwingUtilities.invokeAndWait {
            JOptionPane.showMessageDialog(null, copy.body, copy.title, JOptionPane.WARNING_MESSAGE)
        }
    } catch (_: Exception) {
    }
}

fun main(args: Array<String>) {
    val startupDeepLink = args.firstOrNull { it.startsWith("vabotham://") }
    val os = DesktopOs.detect()
    if (os == DesktopOs.Windows && args.contains(WindowsDesktopCleanup.ARG)) {
        val cleanupResult = SingleInstance(os = os).withPrimaryLock {
            WindowsDesktopCleanup.cleanup(preserveLockFile = true)
        }
        if (cleanupResult == null) {
            System.err.println("Close VaboTham before running --cleanup-user-data.")
            exitProcess(1)
        }
        exitProcess(if (cleanupResult) 0 else 1)
    }
    val singleInstance = SingleInstance(os = os)
    when (singleInstance.launch(startupDeepLink)) {
        SingleInstanceOutcome.Forwarded -> return
        SingleInstanceOutcome.ExistingInstanceUnresponsive -> {
            showUnresponsiveInstanceWarning(os)
            exitProcess(1)
        }
        SingleInstanceOutcome.Primary -> Unit
    }
    val windowIcons = WindowIcon.loadImages()

    // Preserve pre-consent notification behavior before first-run diagnostics/cache files exist.
    val prefs = DesktopPrefs(os = os)
    prefs.migrateLegacyNotificationConsentIfNeeded()
    ClientDiagnostics.init(DesktopBuildConfig.APP_VERSION)
    ClientDiagnostics.installUncaughtHandlers()
    val config = DesktopConfig.load(buildDefaults = DesktopBuildConfig.toDesktopDefaults(), os = os)
    val systemLocaleTag = Locale.getDefault().toLanguageTag()
    val initialLanguageTag = prefs.loadLanguageTag()?.takeIf { SupportedLocales.contains(it) }
    try {
        Locale.setDefault(Locale.forLanguageTag(initialLanguageTag ?: systemLocaleTag))
    } catch (_: Exception) {
    }
    val trayNotifier = TrayDesktopNotifier()
    val notifier: DesktopNotifier = if (os == DesktopOs.Windows) trayNotifier else LinuxDesktopNotifier
    val uriHandlerCheck: () -> UriRegistrationResult = if (os == DesktopOs.Windows) {
        { WindowsDesktopIntegration.ensureUriHandlerRegistered() }
    } else {
        { UriRegistrationResult.Registered }
    }
    val auth = DesktopClerkAuth(
        config = config,
        secretStore = defaultSecretStore(os),
        os = os,
        preSignInUriCheck = uriHandlerCheck,
    )
    val actions = DesktopPlatformActions.default(os, notifier)
    val hooks = DesktopPlatformHooks(notifier = { title, body, critical -> notifier.notify(title, body, critical) })
    val repository = RemoteApiClient(
        baseUrl = config.serverUrl,
        tokenProvider = auth,
        clientPlatform = if (os == DesktopOs.Windows) "windows_desktop" else "linux_desktop",
        appVersion = DesktopBuildConfig.APP_VERSION,
        acceptLanguageProvider = { Locale.getDefault().toLanguageTag() },
    )
    val controller = BoardController(repository, hooks)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + ClientDiagnostics.coroutineExceptionHandler)
    if (os == DesktopOs.Windows) {
        WindowsDesktopIntegration.ensureUriHandlerRegisteredAsync(appScope)
    } else {
        LinuxDesktopIntegration.ensureUriHandlerRegisteredAsync(appScope)
    }

    val restoreWindowRef = AtomicReference<() -> Unit>({})
    val server = singleInstance.listen { message ->
        restoreWindowRef.get().invoke()
        if (message != SingleInstance.SHOW_COMMAND && message.startsWith("vabotham://")) {
            appScope.launch { auth.handleCallback(message) }
        }
    }

    application {
        val windowState = rememberWindowState(width = 1420.dp, height = 900.dp)
        val scope = rememberCoroutineScope()
        val quitting = remember { AtomicBoolean(false) }
        var themeMode by remember { mutableStateOf(prefs.loadThemeMode()) }
        var languageTag by remember { mutableStateOf(initialLanguageTag) }
        var keepInTray by remember { mutableStateOf(prefs.loadKeepInTrayOnClose()) }
        var isWindowVisible by remember { mutableStateOf(true) }
        var windowRestoreTick by remember { mutableIntStateOf(0) }
        var openAgendaRequest by remember { mutableIntStateOf(0) }
        var trayAvailable by remember { mutableStateOf(false) }
        var trayCopy by remember { mutableStateOf<TrayCopy?>(null) }
        val isDark = themeMode.isDark(isSystemInDarkTheme())
        val authState by auth.state.collectAsState()
        val authError by auth.errorMessage.collectAsState()
        val uiState by controller.state.collectAsState()

        val restoreWindow: () -> Unit = remember(windowState) {
            {
                SwingUtilities.invokeLater {
                    isWindowVisible = true
                    windowState.isMinimized = false
                    windowRestoreTick++
                }
            }
        }
        restoreWindowRef.set(restoreWindow)

        val trayRef = remember { AtomicReference<DesktopTrayController?>(null) }
        val quitApp: () -> Unit = remember {
            {
                if (quitting.compareAndSet(false, true)) {
                    trayRef.get()?.dispose()
                    controller.close()
                    appScope.cancel()
                    try {
                        server?.close()
                    } catch (_: Exception) {
                    }
                    singleInstance.cleanup()
                    trayNotifier.controller = null
                    exitApplication()
                }
            }
        }

        val trayController = remember {
            DesktopTrayController(
                onShow = restoreWindow,
                onOpenAgenda = {
                    SwingUtilities.invokeLater {
                        openAgendaRequest++
                        isWindowVisible = true
                        windowState.isMinimized = false
                        windowRestoreTick++
                    }
                },
                onToggleFocusPause = {
                    appScope.launch {
                        when (controller.state.value.focus.state) {
                            FocusState.Running -> controller.pauseFocus()
                            FocusState.Paused -> controller.resumeFocus()
                            FocusState.Idle, FocusState.Completed -> Unit
                        }
                    }
                },
                onQuit = { SwingUtilities.invokeLater { quitApp() } },
            ).also {
                trayRef.set(it)
                trayNotifier.controller = it
            }
        }

        LaunchedEffect(languageTag) {
            try {
                trayCopy = loadTrayCopy()
            } catch (_: Exception) {
            }
        }

        LaunchedEffect(trayCopy != null) {
            val initialCopy = trayCopy ?: return@LaunchedEffect
            val hostSupported = withContext(Dispatchers.IO) { DesktopTrayController.canUseSystemTray() }
            trayController.installOnEdt(
                initial = DesktopTraySnapshot(
                    signedIn = authState is AuthState.SignedIn,
                    agendaDueCount = (uiState.agenda?.overdueCount ?: 0) + (uiState.agenda?.todayCount ?: 0),
                    focusState = uiState.focus.state,
                    focusRemainingSeconds = uiState.focus.remainingSeconds,
                    copy = initialCopy,
                ),
                hostSupported = hostSupported,
            ) { installed ->
                trayAvailable = installed
            }
        }

        DisposableEffect(Unit) {
            onDispose { trayController.dispose() }
        }

        LaunchedEffect(
            trayAvailable,
            authState,
            uiState.agenda?.overdueCount,
            uiState.agenda?.todayCount,
            uiState.focus.state,
            uiState.focus.remainingSeconds,
            trayCopy,
        ) {
            val copy = trayCopy ?: return@LaunchedEffect
            if (trayAvailable) {
                trayController.update(
                    DesktopTraySnapshot(
                        signedIn = authState is AuthState.SignedIn,
                        agendaDueCount = (uiState.agenda?.overdueCount ?: 0) + (uiState.agenda?.todayCount ?: 0),
                        focusState = uiState.focus.state,
                        focusRemainingSeconds = uiState.focus.remainingSeconds,
                        copy = copy,
                    ),
                )
            }
        }

        fun selectThemeMode(mode: ThemeMode) {
            themeMode = mode
            prefs.saveThemeMode(mode)
        }
        fun toggleTheme() {
            selectThemeMode(if (isDark) ThemeMode.Light else ThemeMode.Dark)
        }
        fun selectLanguage(tag: String?) {
            val normalized = tag?.takeIf { SupportedLocales.contains(it) }
            try {
                Locale.setDefault(Locale.forLanguageTag(normalized ?: systemLocaleTag))
            } catch (_: Exception) {
            }
            prefs.saveLanguageTag(normalized)
            languageTag = normalized
        }
        fun toggleKeepInTray(enabled: Boolean) {
            keepInTray = enabled
            prefs.saveKeepInTrayOnClose(enabled)
        }

        LaunchedEffect(Unit) {
            auth.restoreSession()
            if (!startupDeepLink.isNullOrBlank()) {
                auth.handleCallback(startupDeepLink)
            }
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

        Window(
            visible = isWindowVisible,
            onCloseRequest = {
                if (keepInTray && trayController.isAvailable) {
                    isWindowVisible = false
                    val hintCopy = trayCopy
                    if (hintCopy != null) {
                        appScope.launch(Dispatchers.IO) {
                            if (!prefs.loadTrayHintShown()) {
                                prefs.saveTrayHintShown(true)
                                if (appNotificationsEnabled()) {
                                    notifier.notify(hintCopy.runningHintTitle, hintCopy.runningHintBody, false)
                                }
                            }
                        }
                    }
                } else {
                    quitApp()
                }
            },
            onPreviewKeyEvent = { event ->
                if (event.type == KeyEventType.KeyDown &&
                    event.isCtrlPressed &&
                    !event.isAltPressed &&
                    !event.isMetaPressed &&
                    event.key == Key.Q
                ) {
                    quitApp()
                    true
                } else {
                    false
                }
            },
            title = "VaboTham",
            state = windowState,
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(980, 640)
                windowIcons.takeIf { it.isNotEmpty() }?.let { window.iconImages = it }
            }
            LaunchedEffect(windowRestoreTick) {
                if (windowRestoreTick > 0) {
                    window.isVisible = true
                    if ((window.extendedState and Frame.ICONIFIED) != 0) {
                        window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
                    }
                    window.toFront()
                    window.requestFocus()
                }
            }
            DisposableEffect(Unit) {
                val listener = object : WindowAdapter() {
                    override fun windowGainedFocus(e: WindowEvent?) {
                        controller.refreshOnFocus()
                    }
                }
                window.addWindowFocusListener(listener)
                onDispose { window.removeWindowFocusListener(listener) }
            }
            val effectiveLanguageTag = languageTag ?: systemLocaleTag
            val appFontFamily = desktopLocaleFontFamily(effectiveLanguageTag)
            CompositionLocalProvider(LocalPlatformActions provides actions) {
                ProvideDesktopResourceEnvironment(effectiveLanguageTag) {
                    VaboThamTheme(darkTheme = isDark, fontFamily = appFontFamily) {
                        val c = KntTheme.colors
                        when (val state = authState) {
                            AuthState.Loading -> Box(
                                modifier = Modifier.fillMaxSize().background(c.bg),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(color = c.accent)
                            }

                            AuthState.SignedOut, AuthState.SigningIn -> OnboardingScreen(
                                onSignInClick = { scope.launch(Dispatchers.IO) { auth.beginSignIn() } },
                                onToggleTheme = { toggleTheme() },
                                errorMessage = authError,
                                signingIn = state == AuthState.SigningIn,
                            )

                            is AuthState.SignedIn -> DesktopWorkspaceScreen(
                                controller = controller,
                                userEmail = state.email,
                                accountPortalUrl = config.accountPortalUrl,
                                appVersion = DesktopBuildConfig.APP_VERSION,
                                isDark = isDark,
                                onToggleTheme = { toggleTheme() },
                                selectedLanguageTag = languageTag,
                                onSelectLanguage = ::selectLanguage,
                                themeMode = themeMode,
                                onSelectThemeMode = ::selectThemeMode,
                                onSignOut = {
                                    controller.onSignedOut()
                                    scope.launch { auth.signOut() }
                                },
                                keepInTrayEnabled = keepInTray,
                                trayAvailable = trayAvailable,
                                onToggleKeepInTray = ::toggleKeepInTray,
                                openAgendaRequest = openAgendaRequest,
                            )
                        }
                    }
                }
            }
        }
    }
}
