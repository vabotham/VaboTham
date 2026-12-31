package com.vabotham.app

import com.clerk.api.Clerk
import com.clerk.api.network.serialization.ClerkResult
import com.clerk.api.session.GetTokenOptions
import com.vabotham.shared.data.AuthSession
import com.vabotham.shared.data.AuthState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Shared AuthSession/TokenProvider bridge backed by the Clerk Android SDK.
 * Clerk's prebuilt AuthView owns the interactive sign-in UI; the workspace uses the shared account menu.
 */
class AndroidClerkAuth : AuthSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()

    init {
        scope.launch {
            combine(Clerk.isInitialized, Clerk.userFlow) { initialized, user ->
                when {
                    !initialized -> AuthState.Loading
                    user != null -> AuthState.SignedIn(
                        userId = user.id,
                        email = user.emailAddresses?.firstOrNull()?.emailAddress.orEmpty(),
                    )
                    else -> AuthState.SignedOut
                }
            }.collect { _state.value = it }
        }
    }

    override suspend fun getToken(forceRefresh: Boolean, staleToken: String?): String? = try {
        when (val result = Clerk.auth.getToken(GetTokenOptions(skipCache = forceRefresh))) {
            is ClerkResult.Success -> result.value
            is ClerkResult.Failure -> null
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null
    }

    override fun clearTokenCache() {
        // Clerk SDK owns its token cache; RemoteApiClient clears its cached copy.
    }

    override suspend fun restoreSession() {
        // Clerk restores the active session automatically on initialization.
    }

    override fun beginSignIn() {
        // MainActivity shows Clerk's prebuilt AuthView.
    }

    override suspend fun handleCallback(callbackUrl: String): Result<Unit> = Result.success(Unit)

    override suspend fun signOut() {
        try {
            Clerk.auth.signOut()
        } catch (_: Throwable) {
        }
    }
}
