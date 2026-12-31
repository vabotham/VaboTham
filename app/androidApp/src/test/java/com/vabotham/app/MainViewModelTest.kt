package com.vabotham.app

import com.vabotham.shared.data.AuthState
import org.junit.Assert.assertEquals
import org.junit.Test

class MainViewModelTest {
    @Test
    fun resolveMainScreenCoversAuthTransitions() {
        assertEquals(MainScreenState.Loading, resolveMainScreen(AuthState.Loading, false))
        assertEquals(MainScreenState.Onboarding, resolveMainScreen(AuthState.SignedOut, false))
        assertEquals(MainScreenState.ClerkAuth, resolveMainScreen(AuthState.SignedOut, true))
        assertEquals(MainScreenState.ClerkAuth, resolveMainScreen(AuthState.SigningIn, true))
        val signedIn = AuthState.SignedIn(userId = "user_1", email = "user@example.test")
        assertEquals(
            MainScreenState.Workspace(userId = "user_1", email = "user@example.test"),
            resolveMainScreen(signedIn, true),
        )
    }
}
