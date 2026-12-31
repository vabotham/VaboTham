package com.vabotham.server.config

import java.io.ByteArrayOutputStream
import java.net.URI

data class ParsedDatabaseUrl(
    val jdbcUrl: String,
    val username: String?,
    val password: String?,
)

/**
 * Converts Railway/Postgres URI form (postgresql://user:pass@host:port/db?params)
 * into a JDBC URL with credentials extracted and TLS/query parameters preserved.
 *
 * Error messages intentionally never include the raw URL or credentials.
 */
object DatabaseUrl {
    fun parse(raw: String): ParsedDatabaseUrl {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) throw ConfigException("DATABASE_URL must be set")

        var normalized = when {
            trimmed.startsWith("jdbc:postgresql://") -> trimmed.removePrefix("jdbc:")
            trimmed.startsWith("postgresql://") -> trimmed
            trimmed.startsWith("postgres://") -> "postgresql://" + trimmed.removePrefix("postgres://")
            else -> throw ConfigException("DATABASE_URL must start with postgres:// or postgresql://")
        }

        val uri = try {
            URI(normalized)
        } catch (_: Exception) {
            throw ConfigException("invalid DATABASE_URL")
        }
        val host = uri.host
        if (host.isNullOrBlank()) throw ConfigException("invalid DATABASE_URL host")

        val port = if (uri.port == -1) 5432 else uri.port
        if (port !in 1..65535) throw ConfigException("invalid DATABASE_URL port")

        val hostForTls = host.trim('[', ']').lowercase()
        val isLoopback = hostForTls == "localhost" || hostForTls == "127.0.0.1" || hostForTls == "::1"
        if (!isLoopback) {
            val sslModes = queryValues(uri.rawQuery, "sslmode").map { it.lowercase() }
            if (sslModes.isEmpty() || sslModes.any { it !in SECURE_SSL_MODES }) {
                throw ConfigException("DATABASE_URL must set sslmode=require (or stronger) for non-local databases")
            }
        }

        val hostForUrl = if (host.contains(':') && !host.startsWith('[')) "[$host]" else host
        val rawPath = uri.rawPath.orEmpty()
        val query = appendConnectTimeout(uri.rawQuery)
        val jdbcUrl = buildString {
            append("jdbc:postgresql://")
            append(hostForUrl)
            append(':')
            append(port)
            append(rawPath)
            if (query.isNotEmpty()) {
                append('?')
                append(query)
            }
        }

        var username: String? = null
        var password: String? = null
        val userInfo = uri.rawUserInfo
        if (!userInfo.isNullOrEmpty()) {
            val colon = userInfo.indexOf(':')
            if (colon >= 0) {
                username = percentDecode(userInfo.substring(0, colon))
                password = percentDecode(userInfo.substring(colon + 1))
            } else {
                username = percentDecode(userInfo)
            }
        }
        return ParsedDatabaseUrl(jdbcUrl, username, password)
    }

    private val SECURE_SSL_MODES = setOf("require", "verify-ca", "verify-full")

    private fun queryValues(rawQuery: String?, name: String): List<String> {
        if (rawQuery.isNullOrBlank()) return emptyList()
        return rawQuery.split('&').mapNotNull { part ->
            val separator = part.indexOf('=')
            val key = if (separator >= 0) part.substring(0, separator) else part
            // pgjdbc matches property names case-sensitively; only exact "sslmode" is honored.
            if (key != name || separator < 0) null else part.substring(separator + 1)
        }
    }

    private fun appendConnectTimeout(rawQuery: String?): String {
        if (rawQuery.isNullOrBlank()) return "connectTimeout=10"
        val parts = rawQuery.split('&')
        val hasConnectTimeout = parts.any { part ->
            part.substringBefore('=').equals("connectTimeout", ignoreCase = true)
        }
        return if (hasConnectTimeout) rawQuery else "$rawQuery&connectTimeout=10"
    }

    /** Percent-decodes userinfo bytes (UTF-8) without treating '+' as a space. */
    private fun percentDecode(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream(bytes.size)
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            if (b == '%'.code) {
                if (i + 2 >= bytes.size) throw ConfigException("invalid DATABASE_URL")
                val hi = Character.digit(bytes[i + 1].toInt() and 0xFF, 16)
                val lo = Character.digit(bytes[i + 2].toInt() and 0xFF, 16)
                if (hi < 0 || lo < 0) throw ConfigException("invalid DATABASE_URL")
                out.write((hi shl 4) or lo)
                i += 3
            } else {
                out.write(b)
                i += 1
            }
        }
        return out.toString(Charsets.UTF_8)
    }
}
