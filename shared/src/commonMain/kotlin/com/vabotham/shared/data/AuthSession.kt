package com.vabotham.shared.data

import kotlinx.coroutines.flow.StateFlow

sealed interface AuthState {
    data object Loading : AuthState
    data object SignedOut : AuthState
    data object SigningIn : AuthState
    data class SignedIn(val userId: String, val email: String) : AuthState
}

/** Platform-neutral auth/token bridge (desktop PKCE/keyring; Android Clerk SDK later). */
interface TokenProvider {
    suspend fun getToken(forceRefresh: Boolean = false, staleToken: String? = null): String?
    fun clearTokenCache()
}

interface AuthSession : TokenProvider {
    val state: StateFlow<AuthState>
    suspend fun restoreSession()
    fun beginSignIn()
    suspend fun handleCallback(callbackUrl: String): Result<Unit>
    suspend fun signOut()
}
