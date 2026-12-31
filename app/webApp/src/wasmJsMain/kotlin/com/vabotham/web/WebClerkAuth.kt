@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.web

import com.vabotham.shared.data.AuthSession
import com.vabotham.shared.data.AuthState
import com.vabotham.shared.state.UiMessage
import com.vabotham.shared.state.UiMessageKey
import com.vabotham.shared.state.uiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * AuthSession/TokenProvider bridge backed by the official Clerk JS SDK loaded on
 * vabotham.com/app/. Clerk owns session/token storage; no JWT is written to localStorage.
 */
class WebClerkAuth : AuthSession {
    private val appUrl: String = try {
        jsAppBaseUrl()
    } catch (_: Throwable) {
        "/app/"
    }
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()
    private val _error = MutableStateFlow<UiMessage?>(null)
    val errorMessage: StateFlow<UiMessage?> = _error.asStateFlow()

    private val tokenMutex = Mutex()
    private var cachedToken: String? = null
    private var tokenEpoch: Long = 0L
    private var currentUserId: String? = null

    init {
        try {
            jsInitAuth(
                publishableKey = WebBuildConfig.CLERK_PUBLISHABLE_KEY,
                appUrl = appUrl,
                onState = { status, userId, email -> applyAuthState(status, userId, email) },
                onError = { code -> applyAuthError(code) },
            )
        } catch (_: Throwable) {
            _error.value = uiMessage(UiMessageKey.AuthNotConfigured)
            _state.value = AuthState.SignedOut
        }
    }

    private fun applyAuthState(status: String, userId: String, email: String) {
        when (status) {
            "signed_in" -> {
                if (userId.isBlank()) {
                    if (currentUserId != null) {
                        tokenEpoch++
                        currentUserId = null
                    }
                    cachedToken = null
                    _state.value = AuthState.SignedOut
                } else {
                    if (currentUserId != userId) {
                        tokenEpoch++
                        currentUserId = userId
                    }
                    cachedToken = null
                    _error.value = null
                    _state.value = AuthState.SignedIn(userId = userId, email = email)
                }
            }
            "signed_out" -> {
                tokenEpoch++
                currentUserId = null
                cachedToken = null
                _state.value = AuthState.SignedOut
            }
        }
    }

    private fun applyAuthError(code: String) {
        tokenEpoch++
        cachedToken = null
        _error.value = when (code) {
            "missing_key", "clerk_unavailable", "clerk_script_failed", "clerk_pk_invalid" ->
                uiMessage(UiMessageKey.AuthNotConfigured)
            "network" -> uiMessage(UiMessageKey.AuthNetworkError)
            else -> uiMessage(UiMessageKey.AuthOauthError, com.vabotham.shared.state.UiArg.Text("unavailable"))
        }
        if (_state.value == AuthState.Loading || _state.value == AuthState.SigningIn) {
            _state.value = AuthState.SignedOut
        }
    }

    private suspend fun fetchToken(forceRefresh: Boolean): String? = suspendCancellableCoroutine { cont ->
        val callback: (String) -> Unit = { raw ->
            if (cont.isActive) cont.resume(raw.takeIf { it.isNotBlank() })
        }
        try {
            jsGetToken(forceRefresh, callback)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            if (cont.isActive) cont.resume(null)
        }
    }

    override suspend fun getToken(forceRefresh: Boolean, staleToken: String?): String? {
        if (!forceRefresh) {
            val epoch = tokenEpoch
            val token = withTimeoutOrNull(TOKEN_FETCH_TIMEOUT_MS) { fetchToken(false) }
            if (token != null && epoch == tokenEpoch) {
                cachedToken = token
                return token
            }
            return if (epoch == tokenEpoch) token else null
        }
        return tokenMutex.withLock {
            val epoch = tokenEpoch
            val current = cachedToken
            if (staleToken != null && !current.isNullOrBlank() && current != staleToken) {
                return@withLock current
            }
            val refreshed = withTimeoutOrNull(TOKEN_FETCH_TIMEOUT_MS) { fetchToken(true) }
            if (refreshed != null && epoch == tokenEpoch) {
                cachedToken = refreshed
                refreshed
            } else {
                null
            }
        }
    }

    override fun clearTokenCache() {
        tokenEpoch++
        cachedToken = null
    }

    override suspend fun restoreSession() {
        // Clerk JS restores its managed session and reports the signed-in/out state through
        // the auth listener registered in WebClerkAuth.init.
    }

    override fun beginSignIn() {
        _error.value = null
        _state.value = AuthState.SigningIn
        try {
            if (!jsIsAuthStarted()) {
                jsInitAuth(
                    publishableKey = WebBuildConfig.CLERK_PUBLISHABLE_KEY,
                    appUrl = appUrl,
                    onState = { status, userId, email -> applyAuthState(status, userId, email) },
                    onError = { code -> applyAuthError(code) },
                )
            }
            jsBeginSignIn()
        } catch (_: Throwable) {
            _error.value = uiMessage(UiMessageKey.AuthOauthError, com.vabotham.shared.state.UiArg.Text("unavailable"))
            _state.value = AuthState.SignedOut
        }
    }

    override suspend fun handleCallback(callbackUrl: String): Result<Unit> = Result.success(Unit)

    override suspend fun signOut() {
        tokenEpoch++
        currentUserId = null
        cachedToken = null
        _state.value = AuthState.SignedOut
        try {
            jsSignOut()
        } catch (_: Throwable) {
        }
    }

    private companion object {
        const val TOKEN_FETCH_TIMEOUT_MS = 10_000L
    }
}
