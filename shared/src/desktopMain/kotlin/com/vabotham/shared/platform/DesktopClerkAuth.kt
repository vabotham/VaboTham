package com.vabotham.shared.platform

import com.vabotham.core.VaboThamJson
import com.vabotham.shared.data.AuthSession
import com.vabotham.shared.data.AuthState
import com.vabotham.shared.state.UiArg
import com.vabotham.shared.state.UiMessage
import com.vabotham.shared.state.UiMessageKey
import com.vabotham.shared.state.uiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64
import kotlin.coroutines.coroutineContext

class DesktopClerkAuth(
    private val config: DesktopConfig,
    secretStore: SecretStore? = null,
    private val stateDirOverride: File? = null,
    openBrowser: ((String) -> Unit)? = null,
    private val os: DesktopOs = DesktopOs.detect(),
    private val env: Map<String, String> = System.getenv(),
    private val userHome: String = System.getProperty("user.home", ""),
    private val preSignInUriCheck: () -> UriRegistrationResult = { UriRegistrationResult.Registered },
) : AuthSession {
    private val secretStore: SecretStore = secretStore ?: defaultSecretStore(os)
    private val openBrowser: (String) -> Unit = openBrowser ?: { url ->
        openExternalUrl(url, os)
    }
    private data class PkceSession(val verifier: String, val challenge: String, val state: String)

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
    private val tokenMutex = Mutex()
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()
    private val _error = MutableStateFlow<UiMessage?>(null)
    val errorMessage: StateFlow<UiMessage?> = _error.asStateFlow()

    private class AuthTokenFailure(val uiMessage: UiMessage, val httpStatus: Int? = null) : Exception("auth_token_failure")

    @Volatile private var accessToken: String? = null
    @Volatile private var refreshToken: String? = null
    @Volatile private var pending: PkceSession? = null
    private val signInInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    private val stateDir: File by lazy {
        stateDirOverride ?: DesktopPaths(os, env, userHome).stateDir.also { it.mkdirs() }
    }
    private val pendingFile: File get() = File(stateDir, "pkce-pending.properties")

    private fun savePending(session: PkceSession) {
        try {
            stateDir.mkdirs()
            pendingFile.writeText(
                "verifier=${session.verifier}\nstate=${session.state}\ncreated_at=${System.currentTimeMillis()}\n",
            )
            if (os == DesktopOs.Linux) {
                try {
                    Files.setPosixFilePermissions(
                        pendingFile.toPath(),
                        setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    )
                } catch (_: Exception) {
                    pendingFile.setReadable(false, false)
                    pendingFile.setWritable(false, false)
                    pendingFile.setReadable(true, true)
                    pendingFile.setWritable(true, true)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun loadPending(): PkceSession? {
        return try {
            if (!pendingFile.isFile) return null
            val values = pendingFile.readLines().mapNotNull { line ->
                val eq = line.indexOf('=')
                if (eq <= 0) null else line.substring(0, eq).trim() to line.substring(eq + 1).trim()
            }.toMap()
            val verifier = values["verifier"].orEmpty()
            val state = values["state"].orEmpty()
            val createdAt = values["created_at"]?.toLongOrNull() ?: 0L
            val ageMs = System.currentTimeMillis() - createdAt
            if (verifier.isEmpty() || state.isEmpty() || ageMs > 10 * 60 * 1000L || ageMs < -60_000L) {
                clearPending()
                null
            } else {
                PkceSession(verifier, challenge(verifier), state)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun clearPending() {
        try { pendingFile.delete() } catch (_: Exception) {
        }
    }

    private fun b64url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun randomToken(bytes: Int = 32): String {
        val buf = ByteArray(bytes)
        SecureRandom().nextBytes(buf)
        return b64url(buf)
    }

    private fun challenge(verifier: String): String =
        b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.UTF_8)))

    private fun isJwtShape(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        val parts = token.split('.')
        return parts.size == 3 && parts.all { it.isNotEmpty() }
    }

    private fun decodeClaims(jwt: String): JsonObject? {
        val payload = jwt.split('.').getOrNull(1) ?: return null
        return try {
            val bytes = Base64.getUrlDecoder().decode(payload)
            VaboThamJson.parseToJsonElement(bytes.decodeToString()) as? JsonObject
        } catch (_: Exception) {
            null
        }
    }

    private fun claimString(claims: JsonObject?, key: String): String {
        val element = claims?.get(key) as? JsonPrimitive ?: return ""
        if (element is JsonNull) return ""
        return element.content.trim()
    }

    private fun emailFromClaims(claims: JsonObject?): String = claimString(claims, "email")

    private fun jwtOrNull(token: String?): String? =
        if (token != null && isJwtShape(token)) token else null

    private fun userIdFromToken(token: String): String = claimString(decodeClaims(token), "sub")

    private fun emailFromToken(token: String?): String =
        jwtOrNull(token)?.let { emailFromClaims(decodeClaims(it)) }.orEmpty()

    private fun keyringUnavailableError(): UiMessage =
        if (os == DesktopOs.Linux) {
            uiMessage(UiMessageKey.AuthKeyringUnavailableLinux)
        } else {
            uiMessage(UiMessageKey.AuthKeyringUnavailable)
        }

    private fun storedEmail(): String =
        (secretStore.read("user_email") as? SecretReadResult.Found)?.value?.trim().orEmpty()

    private fun persistEmail(email: String) {
        val clean = email.trim()
        if (clean.isNotEmpty()) secretStore.store("user_email", clean)
    }

    private fun clearSecretWithRetry(key: String): Boolean {
        repeat(2) {
            if (secretStore.clear(key)) return true
        }
        return false
    }

    private fun clearStoredAuthSecrets(): Boolean {
        var allCleared = true
        for (key in listOf("access_token", "refresh_token", "user_email")) {
            if (!clearSecretWithRetry(key)) allCleared = false
        }
        return allCleared
    }

    private fun signedInFromToken(token: String, fallbackEmail: String = ""): AuthState.SignedIn? {
        val claims = decodeClaims(token)
        val sub = claimString(claims, "sub")
        if (sub.isEmpty()) return null
        val email = emailFromClaims(claims).ifBlank { fallbackEmail.trim() }
        return AuthState.SignedIn(userId = sub, email = email)
    }

    /** OIDC userinfo fallback for tokens without an email claim; sends the bearer token only to the configured issuer. */
    private fun fetchUserInfoEmail(token: String): String {
        return try {
            val issuer = config.clerkIssuer.trimEnd('/')
            val req = HttpRequest.newBuilder(URI.create("$issuer/oauth/userinfo"))
                .timeout(Duration.ofSeconds(8))
                .header("Accept", "application/json")
                .header("Authorization", "Bearer $token")
                .GET()
                .build()
            val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
            if (resp.statusCode() !in 200..299 || resp.body().length > 64_000) return ""
            val obj = VaboThamJson.parseToJsonElement(resp.body()) as? JsonObject ?: return ""
            val email = emailFromClaims(obj)
            if (email.length <= 320 && email.contains('@')) email else ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun applySignedIn(token: String, fetchMissingEmail: Boolean): AuthState {
        val initial = signedInFromToken(token, storedEmail()) ?: return AuthState.SignedOut
        _state.value = initial
        if (!fetchMissingEmail || initial.email.isNotBlank()) return initial
        val fetched = fetchUserInfoEmail(token)
        if (fetched.isBlank()) return initial
        persistEmail(fetched)
        if (accessToken != token) return initial
        val updated = initial.copy(email = fetched)
        _state.value = updated
        return updated
    }

    private fun tokenExpired(jwt: String, leewaySecs: Long = 30): Boolean {
        val exp = claimString(decodeClaims(jwt), "exp").toLongOrNull() ?: return false
        return exp <= System.currentTimeMillis() / 1000L + leewaySecs
    }

    override suspend fun restoreSession() = withContext(Dispatchers.IO) {
        val accessResult = secretStore.read("access_token")
        val refreshResult = secretStore.read("refresh_token")
        if (accessResult is SecretReadResult.Unavailable || refreshResult is SecretReadResult.Unavailable) {
            accessToken = null
            refreshToken = null
            _error.value = keyringUnavailableError()
            _state.value = AuthState.SignedOut
            return@withContext
        }
        val storedAccess = (accessResult as? SecretReadResult.Found)?.value
        val storedRefresh = (refreshResult as? SecretReadResult.Found)?.value
        refreshToken = storedRefresh
        if (storedAccess != null && isJwtShape(storedAccess) && userIdFromToken(storedAccess).isNotEmpty()) {
            accessToken = storedAccess
            if (!tokenExpired(storedAccess)) {
                applySignedIn(storedAccess, fetchMissingEmail = true)
                return@withContext
            }
        }
        if (!storedRefresh.isNullOrBlank()) {
            val refreshed = refreshTokenInternal()
            if (!refreshed.isNullOrBlank()) {
                accessToken = refreshed
                applySignedIn(refreshed, fetchMissingEmail = true)
                return@withContext
            }
        }
        accessToken = null
        if (refreshToken.isNullOrBlank()) {
            refreshToken = null
            val cleared = clearStoredAuthSecrets()
            if (!cleared) {
                _error.value = keyringUnavailableError()
            } else if (_error.value == null && (storedAccess != null || !storedRefresh.isNullOrBlank())) {
                _error.value = uiMessage(UiMessageKey.AuthSessionExpired)
            }
        }
        _state.value = AuthState.SignedOut
    }

    override fun beginSignIn() {
        if (!signInInFlight.compareAndSet(false, true)) return
        try {
            if (config.clerkIssuer.isBlank() || config.clerkClientId.isBlank()) {
                _error.value = uiMessage(UiMessageKey.AuthNotConfigured)
                _state.value = AuthState.SignedOut
                return
            }
            when (preSignInUriCheck()) {
                UriRegistrationResult.Failed -> {
                    _error.value = uiMessage(UiMessageKey.AuthUriHandlerUnavailable)
                    _state.value = AuthState.SignedOut
                    return
                }
                UriRegistrationResult.SkippedDevRun -> {
                    System.err.println(
                        "VaboTham dev run: vabotham:// URI handler was not registered; " +
                            "register the launcher manually before testing browser sign-in.",
                    )
                }
                UriRegistrationResult.Registered, UriRegistrationResult.AlreadyRegistered -> Unit
            }
            if (!secretStore.isAvailable()) {
                _error.value = keyringUnavailableError()
                _state.value = AuthState.SignedOut
                return
            }
            val verifier = randomToken(32)
            val session = PkceSession(verifier = verifier, challenge = challenge(verifier), state = randomToken(24))
            pending = session
            savePending(session)
            _error.value = null
            _state.value = AuthState.SigningIn
            val query = listOf(
                "client_id" to config.clerkClientId,
                "redirect_uri" to config.redirectUri,
                "response_type" to "code",
                "scope" to "openid profile email offline_access",
                "code_challenge" to session.challenge,
                "code_challenge_method" to "S256",
                "state" to session.state,
            ).joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
            openBrowser("${config.clerkIssuer}/oauth/authorize?$query")
        } finally {
            signInInFlight.set(false)
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

    private fun decode(value: String): String = try {
        java.net.URLDecoder.decode(value, Charsets.UTF_8)
    } catch (_: Exception) {
        value
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }

    private fun failCallback(message: UiMessage, clearPendingFlow: Boolean): Result<Unit> {
        pending = null
        if (clearPendingFlow) clearPending()
        _error.value = message
        _state.value = AuthState.SignedOut
        return Result.failure(IllegalStateException("auth_failed"))
    }

    override suspend fun handleCallback(callbackUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = pending ?: loadPending()
        if (session == null) {
            _error.value = uiMessage(UiMessageKey.AuthSessionNotStarted)
            _state.value = AuthState.SignedOut
            return@withContext Result.failure(IllegalStateException("auth_failed"))
        }
        val prefix = config.redirectUri
        if (!callbackUrl.startsWith(prefix)) {
            return@withContext failCallback(uiMessage(UiMessageKey.AuthInvalidCallback), clearPendingFlow = false)
        }
        if (callbackUrl.length > prefix.length && callbackUrl[prefix.length] !in charArrayOf('?', '/', '#')) {
            return@withContext failCallback(uiMessage(UiMessageKey.AuthInvalidCallback), clearPendingFlow = false)
        }
        val query = callbackUrl.substringAfter('?', "").substringBefore('#')
        val params = query.split('&').mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq <= 0) null else decode(part.substring(0, eq)) to decode(part.substring(eq + 1))
        }.toMap()
        val state = params["state"].orEmpty()
        if (state.isEmpty() || !constantTimeEquals(state, session.state)) {
            return@withContext failCallback(uiMessage(UiMessageKey.AuthStateMismatch), clearPendingFlow = false)
        }
        val oauthErr = params["error"].orEmpty()
        if (oauthErr.isNotEmpty()) {
            val desc = params["error_description"].orEmpty()
            val message = if (desc.isBlank()) {
                uiMessage(UiMessageKey.AuthOauthError, UiArg.Text(oauthErr))
            } else {
                uiMessage(UiMessageKey.AuthOauthErrorDescription, UiArg.Text(oauthErr), UiArg.Text(desc))
            }
            return@withContext failCallback(message, clearPendingFlow = true)
        }
        val code = params["code"].orEmpty()
        if (code.isEmpty()) {
            return@withContext failCallback(uiMessage(UiMessageKey.AuthCallbackMissingCode), clearPendingFlow = true)
        }
        pending = null
        val form = listOf(
            "grant_type" to "authorization_code",
            "client_id" to config.clerkClientId,
            "code" to code,
            "redirect_uri" to config.redirectUri,
            "code_verifier" to session.verifier,
        ).joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
        val result = postToken(form)
        result.fold(
            onSuccess = {
                clearPending()
                applySignedIn(it, fetchMissingEmail = true)
                _error.value = null
                Result.success(Unit)
            },
            onFailure = { failure ->
                clearPending()
                _state.value = AuthState.SignedOut
                val message = (failure as? AuthTokenFailure)?.uiMessage
                    ?: uiMessage(UiMessageKey.AuthNetworkError)
                _error.value = message
                Result.failure(failure)
            },
        )
    }

    private fun postToken(form: String): Result<String> {
        return try {
            val req = HttpRequest.newBuilder(URI.create("${config.clerkIssuer}/oauth/token"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build()
            val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
            if (resp.statusCode() !in 200..299) {
                return Result.failure(
                    AuthTokenFailure(
                        uiMessage(UiMessageKey.AuthTokenRequestFailed, UiArg.Number(resp.statusCode())),
                        httpStatus = resp.statusCode(),
                    ),
                )
            }
            val obj = try {
                VaboThamJson.parseToJsonElement(resp.body()) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return Result.failure(
                AuthTokenFailure(uiMessage(UiMessageKey.AuthInvalidTokenResponse)),
            )
            val (access, idToken, newRefresh) = try {
                Triple(
                    obj["access_token"]?.jsonPrimitive?.content,
                    obj["id_token"]?.jsonPrimitive?.content,
                    obj["refresh_token"]?.jsonPrimitive?.content,
                )
            } catch (_: Exception) {
                return Result.failure(
                    AuthTokenFailure(uiMessage(UiMessageKey.AuthInvalidTokenResponse)),
                )
            }
            val chosen = jwtOrNull(access) ?: jwtOrNull(idToken).orEmpty()
            if (chosen.isEmpty()) return Result.failure(AuthTokenFailure(uiMessage(UiMessageKey.AuthTokenMissingJwt)))
            if (userIdFromToken(chosen).isEmpty()) {
                return Result.failure(AuthTokenFailure(uiMessage(UiMessageKey.AuthInvalidTokenResponse)))
            }
            if (!secretStore.store("access_token", chosen)) {
                accessToken = null
                refreshToken = null
                clearStoredAuthSecrets()
                return Result.failure(AuthTokenFailure(keyringUnavailableError()))
            }
            accessToken = chosen
            persistEmail(emailFromToken(idToken).ifBlank { emailFromToken(access) })
            newRefresh?.takeIf { it.isNotBlank() }?.let {
                if (!secretStore.store("refresh_token", it)) {
                    accessToken = null
                    refreshToken = null
                    clearStoredAuthSecrets()
                    return Result.failure(AuthTokenFailure(keyringUnavailableError()))
                }
                refreshToken = it
            }
            Result.success(chosen)
        } catch (e: Exception) {
            if (e is AuthTokenFailure) Result.failure(e)
            else Result.failure(AuthTokenFailure(uiMessage(UiMessageKey.AuthNetworkError)))
        }
    }

    private fun isAuthFailure(error: Throwable): Boolean {
        if (error is AuthTokenFailure) {
            return error.httpStatus in setOf(400, 401, 403) ||
                error.uiMessage == uiMessage(UiMessageKey.AuthInvalidTokenResponse)
        }
        val msg = error.message.orEmpty()
        return msg.contains("(400)") || msg.contains("(401)") || msg.contains("(403)") ||
            msg.contains("invalid_grant", ignoreCase = true)
    }

    private suspend fun refreshTokenInternal(staleToken: String? = null): String? = tokenMutex.withLock {
        val current = accessToken
        if (current != null && current != staleToken && isJwtShape(current) && !tokenExpired(current)) {
            return@withLock current
        }
        val refresh = refreshToken
        if (refresh.isNullOrBlank()) return@withLock null
        val form = listOf(
            "grant_type" to "refresh_token",
            "client_id" to config.clerkClientId,
            "refresh_token" to refresh,
        ).joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" }
        val result = postToken(form)
        result.fold(
            onSuccess = { it },
            onFailure = { error ->
                val keyringMessage = (error as? AuthTokenFailure)
                    ?.takeIf { it.uiMessage == keyringUnavailableError() }
                    ?.uiMessage
                if (keyringMessage != null || isAuthFailure(error)) {
                    accessToken = null
                    refreshToken = null
                    clearPending()
                    val cleared = clearStoredAuthSecrets()
                    _error.value = keyringMessage ?: when {
                        !cleared -> keyringUnavailableError()
                        else -> uiMessage(UiMessageKey.AuthSessionExpired)
                    }
                    _state.value = AuthState.SignedOut
                }
                null
            },
        )
    }

    override suspend fun getToken(forceRefresh: Boolean, staleToken: String?): String? = withContext(Dispatchers.IO) {
        val current = jwtOrNull(accessToken)
        if (!forceRefresh && current != null && !tokenExpired(current)) return@withContext current
        val refreshed = refreshTokenInternal(if (forceRefresh) staleToken else null)
        if (!refreshed.isNullOrBlank()) {
            val signedIn = signedInFromToken(refreshed, storedEmail())
            if (signedIn != null) {
                accessToken = refreshed
                _state.value = signedIn
                return@withContext refreshed
            }
            accessToken = null
        }
        if (!forceRefresh && current != null && !tokenExpired(current)) return@withContext current
        // Terminal: no usable access token and no refresh token left to recover with.
        if (refreshToken.isNullOrBlank()) {
            accessToken = null
            refreshToken = null
            val cleared = clearStoredAuthSecrets()
            if (!cleared) {
                _error.value = keyringUnavailableError()
            } else if (_state.value != AuthState.SignedOut || _error.value == null) {
                _error.value = uiMessage(UiMessageKey.AuthSessionExpired)
            }
            _state.value = AuthState.SignedOut
        }
        null
    }

    override fun clearTokenCache() {
        // Keep keyring session; just allow fresh token fetch on next request.
    }

    override suspend fun signOut() = withContext(Dispatchers.IO) {
        accessToken = null
        refreshToken = null
        pending = null
        clearPending()
        val cleared = clearStoredAuthSecrets()
        _error.value = if (cleared) null else keyringUnavailableError()
        _state.value = AuthState.SignedOut
    }

    fun clearError() {
        _error.value = null
    }
}
