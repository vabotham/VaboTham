package com.vabotham.shared.platform

import com.vabotham.shared.data.AuthState
import com.vabotham.shared.state.UiArg
import com.vabotham.shared.state.UiMessage
import com.vabotham.shared.state.UiMessageKey
import com.vabotham.shared.state.uiMessage
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesktopClerkAuthTest {
    private fun b64url(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray())

    private fun jwt(sub: String = "user_1", email: String? = "user@example.test", exp: Long = 4102444800): String {
        val emailPart = email?.let { ",\"email\":\"$it\"" }.orEmpty()
        return b64url("""{"alg":"RS256","typ":"JWT"}""") + "." +
            b64url("""{"sub":"$sub"$emailPart,"exp":$exp}""") + ".signature"
    }

    private fun parseQuery(url: String): Map<String, String> {
        val raw = URI(url).rawQuery.orEmpty()
        return raw.split('&').mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) null else URLDecoder.decode(part.substring(0, eq), Charsets.UTF_8) to
                URLDecoder.decode(part.substring(eq + 1), Charsets.UTF_8)
        }.toMap()
    }

    @Test
    fun pkceSignInStoresTokensAndSignOutClearsKeyring() = runBlocking {
        val access = jwt()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/oauth/token") { exchange ->
            val body = exchange.requestBody.bufferedReader().readText()
            val response = if (body.contains("grant_type=authorization_code")) {
                """{"access_token":"$access","refresh_token":"refresh-1"}"""
            } else {
                """{"access_token":"${jwt(sub = "user_2")}","refresh_token":"refresh-2"}"""
            }
            val bytes = response.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            var openedUrl: String? = null
            val store = InMemorySecretStore()
            val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-test").toFile()
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    clerkIssuer = "http://127.0.0.1:${server.address.port}",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            assertNotNull(openedUrl)
            val params = parseQuery(openedUrl!!)
            assertEquals("client-1", params["client_id"])
            assertEquals("S256", params["code_challenge_method"])
            assertTrue(params["code_challenge"]!!.isNotBlank())
            assertTrue(params["state"]!!.isNotBlank())

            val bad = auth.handleCallback("vabotham://auth/callback?code=abc&state=wrong")
            assertTrue(bad.isFailure)

            val ok = auth.handleCallback("vabotham://auth/callback?code=abc&state=${params["state"]}")
            assertTrue(ok.isSuccess, ok.exceptionOrNull()?.message)
            val state = auth.state.value
            assertTrue(state is AuthState.SignedIn)
            assertEquals("user_1", state.userId)
            assertEquals("user@example.test", state.email)
            assertEquals(access, store.value("access_token"))
            assertEquals("refresh-1", store.value("refresh_token"))

            auth.signOut()
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(null, store.value("access_token"))
            assertEquals(null, store.value("refresh_token"))

            // Cold-start callback: new process instance with no in-memory pending flow.
            var secondOpened: String? = null
            val second = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    clerkIssuer = "http://127.0.0.1:${server.address.port}",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = { secondOpened = it },
            )
            second.beginSignIn()
            val secondParams = parseQuery(secondOpened!!)
            val cold = second.handleCallback("vabotham://auth/callback?code=abc&state=${secondParams["state"]}")
            assertTrue(cold.isSuccess, cold.exceptionOrNull()?.message)
            assertTrue(second.state.value is AuthState.SignedIn)
            stateDir.deleteRecursively()
            Unit
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun invalidRefreshTransitionsToSignedOutAndClearsTokens() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/oauth/token") { exchange ->
            val bytes = """{"error":"invalid_grant"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(400, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-expired").toFile()
        try {
            val store = InMemorySecretStore()
            store.store("access_token", jwt(exp = 1))
            store.store("refresh_token", "expired-refresh")
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    clerkIssuer = "http://127.0.0.1:${server.address.port}",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = {},
            )
            auth.restoreSession()
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(null, store.value("access_token"))
            assertEquals(null, store.value("refresh_token"))
            assertEquals(uiMessage(UiMessageKey.AuthSessionExpired), auth.errorMessage.value)
        } finally {
            stateDir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun badCallbacksTransitionToSignedOutWithError() = runBlocking {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-badcb").toFile()
        try {
            var openedUrl: String? = null
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:1",
                    clerkIssuer = "http://127.0.0.1:1",
                    clerkClientId = "client-1",
                ),
                secretStore = InMemorySecretStore(),
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            assertEquals(AuthState.SigningIn, auth.state.value)
            val badScheme = auth.handleCallback("vabotham://wrong/callback?code=x&state=any")
            assertTrue(badScheme.isFailure)
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(uiMessage(UiMessageKey.AuthInvalidCallback), auth.errorMessage.value)

            auth.clearError()
            auth.beginSignIn()
            val state = parseQuery(openedUrl!!)["state"]
            val missingCode = auth.handleCallback("vabotham://auth/callback?state=$state")
            assertTrue(missingCode.isFailure)
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(uiMessage(UiMessageKey.AuthCallbackMissingCode), auth.errorMessage.value)
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun getTokenExpiredWithoutRefreshClearsSession() = runBlocking {
        val expired = jwt(exp = 1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/oauth/token") { exchange ->
            val body = exchange.requestBody.bufferedReader().readText()
            val response = if (body.contains("grant_type=authorization_code")) {
                """{"access_token":"$expired"}"""
            } else {
                """{"error":"invalid_request"}"""
            }
            val bytes = response.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-notoken").toFile()
        try {
            val store = InMemorySecretStore()
            var openedUrl: String? = null
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    clerkIssuer = "http://127.0.0.1:${server.address.port}",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            val state = parseQuery(openedUrl!!)["state"]
            val ok = auth.handleCallback("vabotham://auth/callback?code=abc&state=$state")
            assertTrue(ok.isSuccess, ok.exceptionOrNull()?.message)
            assertTrue(auth.state.value is AuthState.SignedIn)
            assertEquals(expired, store.value("access_token"))

            val token = auth.getToken(forceRefresh = false)
            assertEquals(null, token)
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(null, store.value("access_token"))
            assertEquals(null, store.value("refresh_token"))
            assertEquals(uiMessage(UiMessageKey.AuthSessionExpired), auth.errorMessage.value)
        } finally {
            stateDir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun restoreSessionExpiredWithoutRefreshClearsStoredTokens() = runBlocking {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-restore").toFile()
        try {
            val store = InMemorySecretStore()
            store.store("access_token", jwt(exp = 1))
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:1",
                    clerkIssuer = "http://127.0.0.1:1",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = {},
            )
            auth.restoreSession()
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(null, store.value("access_token"))
            assertEquals(null, store.value("refresh_token"))
            assertEquals(uiMessage(UiMessageKey.AuthSessionExpired), auth.errorMessage.value)
        } finally {
            stateDir.deleteRecursively()
        }
    }
    @Test
    fun oauthErrorPreservesProviderDescription() = runBlocking {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-oauth").toFile()
        try {
            var openedUrl: String? = null
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:1",
                    clerkIssuer = "http://127.0.0.1:1",
                    clerkClientId = "client-1",
                ),
                secretStore = InMemorySecretStore(),
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            val state = parseQuery(openedUrl!!)["state"]
            val result = auth.handleCallback(
                "vabotham://auth/callback?error=access_denied&error_description=User%20cancelled&state=$state",
            )
            assertTrue(result.isFailure)
            assertEquals(
                uiMessage(
                    UiMessageKey.AuthOauthErrorDescription,
                    UiArg.Text("access_denied"),
                    UiArg.Text("User cancelled"),
                ),
                auth.errorMessage.value,
            )
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun malformedTokenResponseMapsToInvalidTokenError() = runBlocking {
        val bodies = listOf(
            "{not-json",
            """{"access_token":"${jwt()}","refresh_token":{"bad":1}}""",
        )
        var calls = 0
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/oauth/token") { exchange ->
            val bytes = bodies[minOf(calls++, bodies.lastIndex)].toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-badjson").toFile()
        try {
            val store = InMemorySecretStore()
            var openedUrl: String? = null
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    clerkIssuer = "http://127.0.0.1:${server.address.port}",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            val firstState = parseQuery(openedUrl!!)["state"]
            val first = auth.handleCallback("vabotham://auth/callback?code=abc&state=$firstState")
            assertTrue(first.isFailure)
            assertEquals(uiMessage(UiMessageKey.AuthInvalidTokenResponse), auth.errorMessage.value)

            auth.beginSignIn()
            val secondState = parseQuery(openedUrl)["state"]
            val second = auth.handleCallback("vabotham://auth/callback?code=abc&state=$secondState")
            assertTrue(second.isFailure)
            assertEquals(uiMessage(UiMessageKey.AuthInvalidTokenResponse), auth.errorMessage.value)
            assertEquals(null, store.value("access_token"))
            assertEquals(null, store.value("refresh_token"))
        } finally {
            stateDir.deleteRecursively()
            server.stop(0)
        }
    }


    @Test
    fun callbackUsesIdTokenEmailAndPersistsAcrossRestore() = runBlocking {
        val access = jwt(email = null)
        val idToken = jwt(email = "id-token@example.test")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/oauth/token") { exchange ->
            val bytes = """{"access_token":"$access","id_token":"$idToken","refresh_token":"refresh-1"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-idtoken").toFile()
        try {
            val store = InMemorySecretStore()
            var openedUrl: String? = null
            val config = DesktopConfig(
                serverUrl = "http://127.0.0.1:${server.address.port}",
                clerkIssuer = "http://127.0.0.1:${server.address.port}",
                clerkClientId = "client-1",
            )
            val auth = DesktopClerkAuth(
                config = config,
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            val state = parseQuery(openedUrl!!)["state"]
            val ok = auth.handleCallback("vabotham://auth/callback?code=abc&state=$state")
            assertTrue(ok.isSuccess, ok.exceptionOrNull()?.message)
            assertEquals("id-token@example.test", (auth.state.value as AuthState.SignedIn).email)
            assertEquals("id-token@example.test", store.value("user_email"))

            val restored = DesktopClerkAuth(
                config = config,
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = {},
            )
            restored.restoreSession()
            assertEquals("id-token@example.test", (restored.state.value as AuthState.SignedIn).email)

            restored.signOut()
            assertEquals(null, store.value("user_email"))
        } finally {
            stateDir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun missingEmailFallsBackToUserInfoForCallbackAndRestore() = runBlocking {
        val access = jwt(email = null)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var userInfoCalls = 0
        server.createContext("/oauth/token") { exchange ->
            val bytes = """{"access_token":"$access","refresh_token":"refresh-1"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/oauth/userinfo") { exchange ->
            userInfoCalls++
            val authorized = exchange.requestHeaders.getFirst("Authorization") == "Bearer $access"
            val bytes = if (authorized) {
                """{"sub":"user_1","email":"userinfo@example.test"}""".toByteArray()
            } else {
                """{"error":"unauthorized"}""".toByteArray()
            }
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(if (authorized) 200 else 401, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-userinfo").toFile()
        try {
            val store = InMemorySecretStore()
            var openedUrl: String? = null
            val config = DesktopConfig(
                serverUrl = "http://127.0.0.1:${server.address.port}",
                clerkIssuer = "http://127.0.0.1:${server.address.port}",
                clerkClientId = "client-1",
            )
            val auth = DesktopClerkAuth(
                config = config,
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            val state = parseQuery(openedUrl!!)["state"]
            val ok = auth.handleCallback("vabotham://auth/callback?code=abc&state=$state")
            assertTrue(ok.isSuccess, ok.exceptionOrNull()?.message)
            assertEquals("userinfo@example.test", (auth.state.value as AuthState.SignedIn).email)
            assertEquals("userinfo@example.test", store.value("user_email"))
            assertEquals(1, userInfoCalls)

            // Legacy keyring session (token stored before email persistence existed).
            val legacyStore = InMemorySecretStore()
            legacyStore.store("access_token", access)
            val restored = DesktopClerkAuth(
                config = config,
                secretStore = legacyStore,
                stateDirOverride = stateDir,
                openBrowser = {},
            )
            restored.restoreSession()
            assertEquals("userinfo@example.test", (restored.state.value as AuthState.SignedIn).email)
            assertEquals("userinfo@example.test", legacyStore.value("user_email"))
            assertEquals(2, userInfoCalls)
        } finally {
            stateDir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun missingSecretToolSurfacesClearErrorBeforeOpeningBrowser() {
        var opened = false
        val unavailableStore = object : SecretStore {
            override fun isAvailable(): Boolean = false
            override fun store(key: String, value: String): Boolean = false
            override fun read(key: String): SecretReadResult = SecretReadResult.Unavailable
            override fun clear(key: String): Boolean = false
        }
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-nokeyring").toFile()
        try {
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "https://api.vabotham.com",
                    clerkIssuer = "https://clerk.vabotham.com",
                    clerkClientId = "client-1",
                ),
                secretStore = unavailableStore,
                stateDirOverride = stateDir,
                openBrowser = { opened = true },
            )
            auth.beginSignIn()
            assertTrue(!opened, "Should not open browser when secret-tool is unavailable")
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(keyringUnavailableUiMessage(), auth.errorMessage.value)
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun keyringStoreFailureSurfacesErrorInsteadOfSilentSuccess() = runBlocking {
        val access = jwt()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/oauth/token") { exchange ->
            val bytes = """{"access_token":"$access","refresh_token":"refresh-1"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-storefail").toFile()
        try {
            var openedUrl: String? = null
            val failingStore = object : SecretStore {
                override fun isAvailable(): Boolean = true
                override fun store(key: String, value: String): Boolean = false
                override fun read(key: String): SecretReadResult = SecretReadResult.Missing
                override fun clear(key: String): Boolean = true
            }
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    clerkIssuer = "http://127.0.0.1:${server.address.port}",
                    clerkClientId = "client-1",
                ),
                secretStore = failingStore,
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            val state = parseQuery(openedUrl!!)["state"]
            val res = auth.handleCallback("vabotham://auth/callback?code=abc&state=$state")
            assertTrue(res.isFailure)
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(keyringUnavailableUiMessage(), auth.errorMessage.value)
        } finally {
            stateDir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun refreshKeyringStoreFailureTransitionsToSignedOutWithKeyringError() = runBlocking {
        val initialAccess = jwt(sub = "user_1", exp = 1L)
        val refreshedAccess = jwt(sub = "user_1", exp = 4102444800L)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/oauth/token") { exchange ->
            val body = exchange.requestBody.bufferedReader().readText()
            val bytes = if (body.contains("grant_type=authorization_code")) {
                """{"access_token":"$initialAccess","refresh_token":"refresh-1"}"""
            } else {
                """{"access_token":"$refreshedAccess","refresh_token":"refresh-2"}"""
            }.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-refresh-fail").toFile()
        try {
            var failRefreshStore = false
            val backing = InMemorySecretStore()
            val store = object : SecretStore {
                override fun isAvailable(): Boolean = true
                override fun store(key: String, value: String): Boolean =
                    if (failRefreshStore && key == "refresh_token") false else backing.store(key, value)

                override fun read(key: String): SecretReadResult = backing.read(key)
                override fun clear(key: String): Boolean = backing.clear(key)
            }
            var openedUrl: String? = null
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    clerkIssuer = "http://127.0.0.1:${server.address.port}",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            val state = parseQuery(openedUrl!!)["state"]
            val callback = auth.handleCallback("vabotham://auth/callback?code=abc&state=$state")
            assertTrue(callback.isSuccess, callback.exceptionOrNull()?.message)

            failRefreshStore = true
            val refreshed = auth.getToken(forceRefresh = true, staleToken = initialAccess)
            assertEquals(null, refreshed)
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(keyringUnavailableUiMessage(), auth.errorMessage.value)
            assertEquals(null, store.value("access_token"))
            assertEquals(null, store.value("refresh_token"))
        } finally {
            stateDir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun tokenWithoutSubjectIsRejectedWithoutSigningIn() = runBlocking {
        val access = jwt(sub = "")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/oauth/token") { exchange ->
            val bytes = """{"access_token":"$access","refresh_token":"refresh-1"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-nosub").toFile()
        try {
            val store = InMemorySecretStore()
            var openedUrl: String? = null
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    clerkIssuer = "http://127.0.0.1:${server.address.port}",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            val state = parseQuery(openedUrl!!)["state"]
            val result = auth.handleCallback("vabotham://auth/callback?code=abc&state=$state")
            assertTrue(result.isFailure)
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(uiMessage(UiMessageKey.AuthInvalidTokenResponse), auth.errorMessage.value)
            assertEquals(null, store.value("access_token"))
            assertEquals(null, store.value("refresh_token"))
        } finally {
            stateDir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun restoreSessionRejectsStoredTokenWithoutSubject() = runBlocking {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-restore-nosub").toFile()
        try {
            val store = InMemorySecretStore()
            store.store("access_token", jwt(sub = ""))
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:1",
                    clerkIssuer = "http://127.0.0.1:1",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = {},
            )
            auth.restoreSession()
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(null, store.value("access_token"))
            assertEquals(uiMessage(UiMessageKey.AuthSessionExpired), auth.errorMessage.value)
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun refreshTokenWithoutSubjectClearsSession() = runBlocking {
        val initialAccess = jwt(sub = "user_1", exp = 4102444800L)
        val refreshAccess = jwt(sub = "")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/oauth/token") { exchange ->
            val body = exchange.requestBody.bufferedReader().readText()
            val response = if (body.contains("grant_type=authorization_code")) {
                """{"access_token":"$initialAccess","refresh_token":"refresh-1"}"""
            } else {
                """{"access_token":"$refreshAccess","refresh_token":"refresh-2"}"""
            }
            val bytes = response.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-refresh-nosub").toFile()
        try {
            val store = InMemorySecretStore()
            var openedUrl: String? = null
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:${server.address.port}",
                    clerkIssuer = "http://127.0.0.1:${server.address.port}",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = { openedUrl = it },
            )
            auth.beginSignIn()
            val state = parseQuery(openedUrl!!)["state"]
            val callback = auth.handleCallback("vabotham://auth/callback?code=abc&state=$state")
            assertTrue(callback.isSuccess, callback.exceptionOrNull()?.message)

            val refreshed = auth.getToken(forceRefresh = true, staleToken = initialAccess)
            assertEquals(null, refreshed)
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(uiMessage(UiMessageKey.AuthSessionExpired), auth.errorMessage.value)
            assertEquals(null, store.value("access_token"))
            assertEquals(null, store.value("refresh_token"))
        } finally {
            stateDir.deleteRecursively()
            server.stop(0)
        }
    }

    private fun keyringUnavailableUiMessage(): UiMessage =
        if (DesktopOs.detect() == DesktopOs.Linux) {
            uiMessage(UiMessageKey.AuthKeyringUnavailableLinux)
        } else {
            uiMessage(UiMessageKey.AuthKeyringUnavailable)
        }

    private fun SecretStore.value(key: String): String? =
        when (val result = read(key)) {
            is SecretReadResult.Found -> result.value
            SecretReadResult.Missing, SecretReadResult.Unavailable -> null
        }

    @Test
    fun restoreSessionKeyringUnavailableKeepsSecretsAndSurfacesError() = runBlocking {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-restore-unavailable").toFile()
        try {
            val backing = InMemorySecretStore()
            backing.store("access_token", jwt())
            backing.store("refresh_token", "refresh-1")
            val clearKeys = mutableListOf<String>()
            val store = object : SecretStore {
                override fun isAvailable(): Boolean = true
                override fun store(key: String, value: String): Boolean = backing.store(key, value)
                override fun read(key: String): SecretReadResult =
                    if (key == "refresh_token") SecretReadResult.Unavailable else backing.read(key)
                override fun clear(key: String): Boolean {
                    clearKeys += key
                    return backing.clear(key)
                }
            }
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "https://api.vabotham.com",
                    clerkIssuer = "https://clerk.vabotham.com",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = {},
            )
            auth.restoreSession()
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(keyringUnavailableUiMessage(), auth.errorMessage.value)
            assertTrue(clearKeys.isEmpty(), "Unavailable/read error must not clear stored secrets")
            assertTrue(backing.read("access_token") is SecretReadResult.Found)
            assertTrue(backing.read("refresh_token") is SecretReadResult.Found)
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun restoreSessionReadsBothTokensBeforeClearingWhenOneIsMissingAndOtherUnavailable() = runBlocking {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-restore-order").toFile()
        try {
            val reads = mutableListOf<String>()
            val clears = mutableListOf<String>()
            val store = object : SecretStore {
                override fun isAvailable(): Boolean = true
                override fun store(key: String, value: String): Boolean = true
                override fun read(key: String): SecretReadResult {
                    reads += key
                    return if (key == "access_token") SecretReadResult.Missing else SecretReadResult.Unavailable
                }
                override fun clear(key: String): Boolean {
                    clears += key
                    return true
                }
            }
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "https://api.vabotham.com",
                    clerkIssuer = "https://clerk.vabotham.com",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = {},
            )
            auth.restoreSession()
            assertEquals(listOf("access_token", "refresh_token"), reads)
            assertTrue(clears.isEmpty())
            assertEquals(keyringUnavailableUiMessage(), auth.errorMessage.value)
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun uriHandlerFailureBlocksSignInAndDevRunIsAllowed() {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-uri").toFile()
        try {
            var opened = false
            val failed = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "https://api.vabotham.com",
                    clerkIssuer = "https://clerk.vabotham.com",
                    clerkClientId = "client-1",
                ),
                secretStore = InMemorySecretStore(),
                stateDirOverride = stateDir,
                openBrowser = { opened = true },
                preSignInUriCheck = { UriRegistrationResult.Failed },
            )
            failed.beginSignIn()
            assertTrue(!opened)
            assertEquals(uiMessage(UiMessageKey.AuthUriHandlerUnavailable), failed.errorMessage.value)

            var devOpened = false
            val dev = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "https://api.vabotham.com",
                    clerkIssuer = "https://clerk.vabotham.com",
                    clerkClientId = "client-1",
                ),
                secretStore = InMemorySecretStore(),
                stateDirOverride = stateDir,
                openBrowser = { devOpened = true },
                preSignInUriCheck = { UriRegistrationResult.SkippedDevRun },
            )
            dev.beginSignIn()
            assertTrue(devOpened)
            assertEquals(AuthState.SigningIn, dev.state.value)
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun signOutClearFailureSurfacesKeyringErrorAndRetries() = runBlocking {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-signout-clear-fail").toFile()
        try {
            val backing = InMemorySecretStore()
            backing.store("access_token", jwt())
            backing.store("refresh_token", "refresh-1")
            backing.store("user_email", "user@example.test")
            var clearAttempts = 0
            val failingClearStore = object : SecretStore {
                override fun isAvailable(): Boolean = true
                override fun store(key: String, value: String): Boolean = backing.store(key, value)
                override fun read(key: String): SecretReadResult = backing.read(key)
                override fun clear(key: String): Boolean {
                    clearAttempts++
                    return false
                }
            }
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "https://api.vabotham.com",
                    clerkIssuer = "https://clerk.vabotham.com",
                    clerkClientId = "client-1",
                ),
                secretStore = failingClearStore,
                stateDirOverride = stateDir,
                openBrowser = {},
            )
            auth.signOut()
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(keyringUnavailableUiMessage(), auth.errorMessage.value)
            assertTrue(clearAttempts >= 6, "expected retries for all three secrets, got $clearAttempts")
            assertTrue(backing.read("access_token") is SecretReadResult.Found)
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun restoreSessionExpiredClearFailureSurfacesKeyringError() = runBlocking {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-restore-clear-fail").toFile()
        try {
            val backing = InMemorySecretStore()
            backing.store("access_token", jwt(exp = 1))
            val store = object : SecretStore {
                override fun isAvailable(): Boolean = true
                override fun store(key: String, value: String): Boolean = backing.store(key, value)
                override fun read(key: String): SecretReadResult = backing.read(key)
                override fun clear(key: String): Boolean = false
            }
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "http://127.0.0.1:1",
                    clerkIssuer = "http://127.0.0.1:1",
                    clerkClientId = "client-1",
                ),
                secretStore = store,
                stateDirOverride = stateDir,
                openBrowser = {},
            )
            auth.restoreSession()
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(keyringUnavailableUiMessage(), auth.errorMessage.value)
            assertTrue(backing.read("access_token") is SecretReadResult.Found)
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun explicitWindowsOsSelectsWindowsCredentialStoreByDefault() {
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-windows-default").toFile()
        try {
            var opened = false
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "https://api.vabotham.com",
                    clerkIssuer = "https://clerk.vabotham.com",
                    clerkClientId = "client-1",
                ),
                stateDirOverride = stateDir,
                openBrowser = { opened = true },
                os = DesktopOs.Windows,
            )
            auth.beginSignIn()
            if (DesktopOs.detect() == DesktopOs.Windows) {
                assertTrue(opened, "Windows Credential Manager should be selected by default")
                assertEquals(AuthState.SigningIn, auth.state.value)
            } else {
                assertEquals(uiMessage(UiMessageKey.AuthKeyringUnavailable), auth.errorMessage.value)
            }
        } finally {
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun windowsRealCredentialManagerSignOutClearsAllSecrets() {
        if (DesktopOs.detect() != DesktopOs.Windows) return
        if (System.getenv("VABOTHAM_WINDOWS_REAL_CREDENTIAL_TEST") != "1") return
        runBlocking {
        val keys = listOf("access_token", "refresh_token", "user_email")
        keys.forEach { WindowsCredentialStore.clear(it) }
        val stateDir = java.nio.file.Files.createTempDirectory("vabotham-auth-windows-signout").toFile()
        try {
            assertTrue(WindowsCredentialStore.isAvailable())
            assertTrue(WindowsCredentialStore.store("access_token", jwt()))
            assertTrue(WindowsCredentialStore.store("refresh_token", "refresh-windows"))
            assertTrue(WindowsCredentialStore.store("user_email", "windows@example.test"))
            val auth = DesktopClerkAuth(
                config = DesktopConfig(
                    serverUrl = "https://api.vabotham.com",
                    clerkIssuer = "https://clerk.vabotham.com",
                    clerkClientId = "client-1",
                ),
                secretStore = WindowsCredentialStore,
                stateDirOverride = stateDir,
                openBrowser = {},
                os = DesktopOs.Windows,
            )
            auth.signOut()
            assertEquals(AuthState.SignedOut, auth.state.value)
            assertEquals(null, auth.errorMessage.value)
            keys.forEach { key ->
                assertTrue(WindowsCredentialStore.read(key) is SecretReadResult.Missing, "credential target $key should be removed")
            }
        } finally {
            keys.forEach { WindowsCredentialStore.clear(it) }
            stateDir.deleteRecursively()
        }
        }
    }
}