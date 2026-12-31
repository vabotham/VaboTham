package com.vabotham.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clerk.ui.auth.AuthView
import com.vabotham.app.alerts.FocusTimerService
import com.vabotham.app.alerts.ReminderScheduler
import com.vabotham.app.widget.WidgetDeepLink
import com.vabotham.app.widget.WidgetSnapshotStore
import com.vabotham.shared.platform.LocalPlatformActions
import com.vabotham.shared.platform.bindAppConsentOwner
import com.vabotham.shared.ui.screens.MobileWorkspaceScreen
import com.vabotham.shared.ui.screens.OnboardingScreen
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.VaboThamTheme

class MainActivity : AppCompatActivity() {
    private val mainViewModel: MainViewModel by viewModels()
    private val boardViewModel: BoardViewModel by viewModels()
    private val exportSaveViewModel: AndroidExportSaveViewModel by viewModels()
    private val widgetOpenAgendaSeq = mutableIntStateOf(0)
    private val widgetOpenFocusSeq = mutableIntStateOf(0)
    private val widgetQuickAddSeq = mutableIntStateOf(0)
    private var restoredPendingNotificationToken: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoredPendingNotificationToken = AndroidNotificationRequests.pendingToken(applicationContext)
        handleNotificationDeepLink(intent)
        enableEdgeToEdge()
        setContent {
            val screen by mainViewModel.screen.collectAsStateWithLifecycle()
            val themeMode by mainViewModel.themeMode.collectAsStateWithLifecycle()
            val languageTag by mainViewModel.languageTag.collectAsStateWithLifecycle()
            val settingsLoaded by mainViewModel.settingsLoaded.collectAsStateWithLifecycle()
            val isDark = themeMode.isDark(isSystemInDarkTheme())
            var localeInitialized by remember { mutableStateOf(false) }
            LaunchedEffect(settingsLoaded, languageTag) {
                if (!settingsLoaded) return@LaunchedEffect
                if (!localeInitialized) {
                    localeInitialized = true
                    val observed = AndroidLocaleManager.observePlatformLocale(applicationContext)
                    val decision = AndroidLocaleManager.reconcileBeforeApply(
                        platformTag = observed.explicitTag,
                        authoritativeSystemDefault = observed.authoritativeSystemDefault,
                        platformSynced = AndroidLocaleManager.isPlatformLocaleSynced(applicationContext),
                        storedTag = languageTag,
                    )
                    if (decision.adopt) {
                        mainViewModel.setLanguageTag(decision.languageTag)
                        return@LaunchedEffect
                    }
                }
                AndroidLocaleManager.apply(applicationContext, languageTag)
                ReminderScheduler.ensureChannels(applicationContext)
            }

            LaunchedEffect(screen) {
                if (screen !is MainScreenState.Workspace && screen !is MainScreenState.Loading) {
                    boardViewModel.controller.onSignedOut()
                    exportSaveViewModel.clear()
                    WidgetSnapshotStore.clearForSignOut(applicationContext)
                }
            }

            val platformActions = rememberAndroidPlatformActions(exportSaveViewModel)

            VaboThamTheme(darkTheme = isDark) {
                val c = KntTheme.colors
                when (val state = if (settingsLoaded) screen else MainScreenState.Loading) {
                    MainScreenState.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize().background(c.bg),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = c.accent)
                        }
                    }

                    MainScreenState.Onboarding -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(c.bg)
                                .safeDrawingPadding(),
                        ) {
                            OnboardingScreen(
                                onSignInClick = mainViewModel::openClerkAuth,
                                onToggleTheme = { mainViewModel.toggleDarkMode(isDark) },
                            )
                        }
                    }

                    MainScreenState.ClerkAuth -> {
                        BackHandler(onBack = mainViewModel::closeClerkAuth)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(c.bg)
                                .safeDrawingPadding(),
                            contentAlignment = Alignment.Center,
                        ) {
                            AuthView(onDismiss = mainViewModel::closeClerkAuth)
                        }
                    }

                    is MainScreenState.Workspace -> {
                        LaunchedEffect(state.userId, state.email) {
                            if (bindAppConsentOwner(state.userId)) {
                                ReminderScheduler.cancelAll(applicationContext)
                                FocusTimerService.stop(applicationContext)
                            }
                            boardViewModel.controller.bindSession(userId = state.userId, userEmail = state.email)
                        }
                        CompositionLocalProvider(LocalPlatformActions provides platformActions) {
                            MobileWorkspaceScreen(
                                controller = boardViewModel.controller,
                                userEmail = state.email,
                                accountPortalUrl = BuildConfig.ACCOUNT_PORTAL_URL,
                                appVersion = BuildConfig.VERSION_NAME,
                                isDark = isDark,
                                onToggleTheme = { mainViewModel.toggleDarkMode(isDark) },
                                selectedLanguageTag = languageTag,
                                onSelectLanguage = mainViewModel::setLanguageTag,
                                themeMode = themeMode,
                                onSelectThemeMode = mainViewModel::setThemeMode,
                                onSignOut = mainViewModel::signOut,
                                openAgendaRequest = widgetOpenAgendaSeq.intValue,
                                openFocusRequest = widgetOpenFocusSeq.intValue,
                                quickAddRequest = widgetQuickAddSeq.intValue,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        restoredPendingNotificationToken?.let { token ->
            if (AndroidNotificationRequests.pendingToken(applicationContext) == token) {
                AndroidNotificationRequests.reconcilePending(applicationContext)
            }
            restoredPendingNotificationToken = null
        }
        super.onResume()
        boardViewModel.controller.refreshOnFocus()
        if (ReminderScheduler.consumeExactAlarmPromptPending(this)) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:$packageName"),
                    ),
                )
            } catch (_: Throwable) {
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationDeepLink(intent)
    }

    private fun handleNotificationDeepLink(intent: Intent?) {
        when (val widgetTarget = WidgetDeepLink.parse(intent)) {
            WidgetDeepLink.Target.OpenAgenda -> {
                widgetOpenAgendaSeq.intValue++
                WidgetDeepLink.clearExtras(intent)
                return
            }
            WidgetDeepLink.Target.OpenFocus -> {
                widgetOpenFocusSeq.intValue++
                WidgetDeepLink.clearExtras(intent)
                return
            }
            WidgetDeepLink.Target.QuickAdd -> {
                widgetQuickAddSeq.intValue++
                WidgetDeepLink.clearExtras(intent)
                return
            }
            is WidgetDeepLink.Target.OpenCard -> {
                boardViewModel.controller.requestOpenCard(boardId = widgetTarget.boardId, cardId = widgetTarget.cardId)
                WidgetDeepLink.clearExtras(intent)
                return
            }
            null -> Unit
        }
        val cardId = intent?.getStringExtra(ReminderScheduler.EXTRA_CARD_ID)?.takeIf { it.isNotEmpty() } ?: return
        val boardId = intent.getStringExtra(ReminderScheduler.EXTRA_BOARD_ID)?.takeIf { it.isNotEmpty() }
        boardViewModel.controller.requestOpenCard(boardId = boardId, cardId = cardId)
        intent.removeExtra(ReminderScheduler.EXTRA_CARD_ID)
        intent.removeExtra(ReminderScheduler.EXTRA_BOARD_ID)
    }
}
