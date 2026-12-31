package com.vabotham.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vabotham.shared.data.AuthState
import com.vabotham.shared.i18n.SupportedLocales
import com.vabotham.shared.state.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface MainScreenState {
    data object Loading : MainScreenState
    data object Onboarding : MainScreenState
    data object ClerkAuth : MainScreenState
    data class Workspace(val userId: String, val email: String) : MainScreenState
}

/** Pure resolver so startup/auth transitions are trivially unit-tested (DEV-UX0 / DEV-UX1). */
fun resolveMainScreen(authState: AuthState, showingClerkAuth: Boolean): MainScreenState = when (authState) {
    AuthState.Loading -> MainScreenState.Loading
    is AuthState.SignedIn -> MainScreenState.Workspace(userId = authState.userId, email = authState.email)
    AuthState.SignedOut, AuthState.SigningIn ->
        if (showingClerkAuth) MainScreenState.ClerkAuth else MainScreenState.Onboarding
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = AppPreferences(application.applicationContext)
    private val prefWriteMutex = Mutex()
    private var pendingPrefWrites = 0
    private val showingClerkAuth = MutableStateFlow(false)

    private val _screen = MutableStateFlow<MainScreenState>(MainScreenState.Loading)
    val screen: StateFlow<MainScreenState> = _screen.asStateFlow()

    private val _themeMode = MutableStateFlow(ThemeMode.System)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _languageTag = MutableStateFlow<String?>(null)
    val languageTag: StateFlow<String?> = _languageTag.asStateFlow()

    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

    init {
        viewModelScope.launch {
            prefs.prefsFlow.collect { stored ->
                // Ignore intermediate persisted snapshots while optimistic UI writes are pending;
                // the local values already reflect the latest user selection.
                if (pendingPrefWrites == 0) {
                    _themeMode.value = stored.themeMode
                    _languageTag.value = stored.languageTag
                }
                _settingsLoaded.value = true
            }
        }
        viewModelScope.launch {
            AndroidGraph.auth.state.collect { auth ->
                if (auth is AuthState.SignedIn) showingClerkAuth.value = false
            }
        }
        viewModelScope.launch {
            combine(AndroidGraph.auth.state, showingClerkAuth) { auth, showAuth ->
                resolveMainScreen(auth, showAuth)
            }.collect { next ->
                _screen.value = next
            }
        }
    }

    fun openClerkAuth() {
        showingClerkAuth.value = true
    }

    fun closeClerkAuth() {
        showingClerkAuth.value = false
    }

    fun toggleDarkMode(currentlyDark: Boolean) {
        setThemeMode(if (currentlyDark) ThemeMode.Light else ThemeMode.Dark)
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        pendingPrefWrites++
        viewModelScope.launch {
            try {
                prefWriteMutex.withLock { prefs.setThemeMode(mode) }
            } finally {
                pendingPrefWrites--
            }
        }
    }

    fun setLanguageTag(tag: String?) {
        val normalized = tag?.takeIf { SupportedLocales.contains(it) }
        _languageTag.value = normalized
        // Apply Locale.getDefault + AppCompat/platform locale immediately so API 33+ background
        // resolution and Compose resources never observe a stale intermediate state.
        AndroidLocaleManager.apply(getApplication(), normalized)
        pendingPrefWrites++
        viewModelScope.launch {
            try {
                prefWriteMutex.withLock { prefs.setLanguageTag(normalized) }
            } finally {
                pendingPrefWrites--
            }
        }
    }

    fun signOut() {
        viewModelScope.launch { AndroidGraph.auth.signOut() }
    }
}
