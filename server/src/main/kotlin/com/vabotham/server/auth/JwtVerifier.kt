package com.vabotham.server.auth

import com.vabotham.core.VaboThamJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.math.BigInteger

object Base64Url {
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun encode(bytes: ByteArray): String = encoder.encodeToString(bytes)

    /** RFC 4648 base64url decode (strips trailing '=', strict chars, rejects len % 4 == 1). */
    fun decode(value: String): ByteArray? {
        var end = value.length
        while (end > 0 && value[end - 1] == '=') end--
        val cleaned = value.substring(0, end)
        if (cleaned.length % 4 == 1) return null
        for (i in 0 until cleaned.length) {
            val c = cleaned[i]
            val valid = (c in 'A'..'Z') || (c in 'a'..'z') || (c in '0'..'9') || c == '-' || c == '_'
            if (!valid) return null
        }
        val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
        return try {
            decoder.decode(padded)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

class JwksParseException(message: String) : RuntimeException(message)

object JwksParser {
    fun parse(body: String): Map<String, RSAPublicKey> {
        val root = try {
            parseJsonObject(body)
        } catch (_: Exception) {
            throw JwksParseException("JWKS JSON parse failed")
        } ?: throw JwksParseException("JWKS JSON parse failed")

        val keysElement = root["keys"]
        if (keysElement !is JsonArray) throw JwksParseException("JWKS missing keys array")

        val keys = LinkedHashMap<String, RSAPublicKey>()
        for (element in keysElement) {
            val jwk = element as? JsonObject ?: continue
            if (jwk.stringValue("kty") != "RSA") continue
            if (jwk.containsKey("use") && jwk.stringValue("use") != "sig") continue
            if (jwk.containsKey("alg") && jwk.stringValue("alg") != "RS256") continue
            val kid = jwk.stringValue("kid") ?: continue
            val n = jwk.stringValue("n") ?: continue
            val e = jwk.stringValue("e") ?: continue
            val nBytes = Base64Url.decode(n)
                ?: throw JwksParseException("invalid JWK modulus/exponent encoding")
            val eBytes = Base64Url.decode(e)
                ?: throw JwksParseException("invalid JWK modulus/exponent encoding")
            val publicKey = try {
                KeyFactory.getInstance("RSA").generatePublic(
                    RSAPublicKeySpec(BigInteger(1, nBytes), BigInteger(1, eBytes)),
                ) as RSAPublicKey
            } catch (_: Exception) {
                throw JwksParseException("failed to construct RSA public key")
            }
            // Duplicate kid values keep the first entry.
            if (!keys.containsKey(kid)) keys[kid] = publicKey
        }
        if (keys.isEmpty()) throw JwksParseException("JWKS contained no usable RSA keys")
        return keys
    }

    private fun parseJsonObject(text: String): JsonObject? {
        val element = VaboThamJson.parseToJsonElement(text)
        return element as? JsonObject
    }

    private fun JsonObject.stringValue(name: String): String? {
        val element = this[name] ?: return null
        if (element is JsonPrimitive && element.isString) return element.content
        return null
    }
}

data class VerifiedClaims(
    val userId: String,
    val email: String?,
)

sealed interface JwtResult {
    data class Valid(val claims: VerifiedClaims) : JwtResult
    data class Invalid(val message: String) : JwtResult
}

data class JwksSnapshot(
    val keysByKid: Map<String, RSAPublicKey>,
    val fetchedEpochSecs: Long,
)

/**
 * RS256-only Clerk JWT verifier.
 * Pure verification/cache state; network refresh lives in JwksRefresher.
 */
class JwtVerifier(
    val issuer: String,
    val expectedAudience: String = "",
    val expectedAzp: String = "",
) {
    @Volatile
    private var snapshot: JwksSnapshot? = null

    fun updateJwks(newSnapshot: JwksSnapshot) {
        snapshot = newSnapshot
    }

    fun loadSnapshot(): JwksSnapshot? = snapshot

    fun needsRefresh(nowEpochSecs: Long): Boolean {
        val current = snapshot ?: return true
        return nowEpochSecs - current.fetchedEpochSecs >= JWKS_TTL_SECS
    }

    fun hasKid(token: String): Boolean {
        val dot1 = token.indexOf('.')
        if (dot1 < 0) return false
        val headerBytes = Base64Url.decode(token.substring(0, dot1)) ?: return false
        val header = try {
            VaboThamJson.parseToJsonElement(headerBytes.toString(Charsets.UTF_8)) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return false
        val kid = header.stringValue("kid") ?: return false
        val current = snapshot ?: return false
        return current.keysByKid.containsKey(kid)
    }

    fun verifyBearer(token: String, nowEpochSecs: Long): JwtResult {
        if (token.toByteArray(Charsets.UTF_8).size > MAX_TOKEN_BYTES) {
            return JwtResult.Invalid("token exceeds maximum allowed length")
        }
        val dot1 = token.indexOf('.')
        if (dot1 < 0) return JwtResult.Invalid("opaque tokens rejected; JWT required")
        val dot2 = token.indexOf('.', dot1 + 1)
        if (dot2 < 0) return JwtResult.Invalid("invalid JWT structure")
        if (token.indexOf('.', dot2 + 1) >= 0) return JwtResult.Invalid("invalid JWT structure")

        val headerB64 = token.substring(0, dot1)
        val payloadB64 = token.substring(dot1 + 1, dot2)
        val signatureB64 = token.substring(dot2 + 1)
        if (headerB64.isEmpty() || payloadB64.isEmpty() || signatureB64.isEmpty()) {
            return JwtResult.Invalid("empty JWT segment")
        }

        val headerBytes = Base64Url.decode(headerB64)
        val payloadBytes = Base64Url.decode(payloadB64)
        val signatureBytes = Base64Url.decode(signatureB64)
        if (headerBytes == null || payloadBytes == null || signatureBytes == null) {
            return JwtResult.Invalid("invalid JWT base64url encoding")
        }

        val header = parseJsonObject(headerBytes) ?: return JwtResult.Invalid("invalid JWT JSON")
        val claims = parseJsonObject(payloadBytes) ?: return JwtResult.Invalid("invalid JWT JSON")

        val alg = header.stringValue("alg")
        val kid = header.stringValue("kid")
        if (alg != "RS256" || kid == null) {
            return JwtResult.Invalid("unsupported JWT algorithm or missing kid")
        }

        val current = snapshot ?: return JwtResult.Invalid("JWKS cache not initialized")
        val key = current.keysByKid[kid] ?: return JwtResult.Invalid("unknown signing key id")

        val signingInput = token.substring(0, dot2).toByteArray(Charsets.UTF_8)
        val signatureValid = try {
            val verifier = java.security.Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(signingInput)
            verifier.verify(signatureBytes)
        } catch (_: Exception) {
            false
        }
        if (!signatureValid) return JwtResult.Invalid("JWT signature verification failed")

        if (claims.stringValue("iss") != issuer) {
            return JwtResult.Invalid("invalid token issuer")
        }

        if (expectedAudience.isNotBlank()) {
            val aud = claims["aud"]
            val matched = when {
                aud is JsonPrimitive && aud.isString -> aud.content == expectedAudience
                aud is JsonArray -> aud.any {
                    it is JsonPrimitive && it.isString && it.content == expectedAudience
                }
                else -> false
            }
            if (!matched) return JwtResult.Invalid("invalid token audience")
        }

        if (expectedAzp.isNotBlank()) {
            if (claims.stringValue("azp") != expectedAzp) {
                return JwtResult.Invalid("invalid authorized party")
            }
        }

        val exp = claims.integralValue("exp")
        if (exp == null || exp < nowEpochSecs - CLOCK_LEEWAY_SECS) {
            return JwtResult.Invalid("token expired")
        }
        if (exp > nowEpochSecs + MAX_TOKEN_TTL_SECS + CLOCK_LEEWAY_SECS) {
            return JwtResult.Invalid("token lifetime exceeds maximum")
        }

        if (claims.containsKey("nbf")) {
            val nbf = claims.integralValue("nbf")
                ?: return JwtResult.Invalid("invalid nbf claim")
            if (nbf > nowEpochSecs + CLOCK_LEEWAY_SECS) {
                return JwtResult.Invalid("token not yet valid")
            }
        }

        val subRaw = claims.stringValue("sub") ?: return JwtResult.Invalid("missing sub claim")
        val sub = subRaw.trim { it == ' ' || it == '\t' || it == '\n' || it == '\r' }
        if (sub.isEmpty()) return JwtResult.Invalid("empty sub claim")

        val email = claims.stringValue("email")
        return JwtResult.Valid(VerifiedClaims(userId = sub, email = email))
    }

    private fun parseJsonObject(bytes: ByteArray): JsonObject? {
        return try {
            val element = VaboThamJson.parseToJsonElement(bytes.toString(Charsets.UTF_8))
            element as? JsonObject
        } catch (_: Exception) {
            null
        }
    }

    private fun JsonObject.stringValue(name: String): String? {
        val element = this[name] ?: return null
        if (element is JsonPrimitive && element.isString) return element.content
        return null
    }

    private fun JsonObject.integralValue(name: String): Long? {
        val element = this[name] as? JsonPrimitive ?: return null
        if (element.isString) return null
        return element.content.toLongOrNull()
    }

    companion object {
        const val JWKS_TTL_SECS = 600L
        const val CLOCK_LEEWAY_SECS = 10L
        const val MAX_TOKEN_TTL_SECS = 86_400L
        const val MAX_TOKEN_BYTES = 8192
    }
}
