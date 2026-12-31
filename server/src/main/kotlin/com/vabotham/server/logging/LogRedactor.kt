package com.vabotham.server.logging

/**
 * Redacts credentials and tokens before log fields are serialized.
 *
 * Defense-in-depth: request handling never logs Authorization headers or JWT payloads, but
 * third-party exception messages (Hikari/JDBC/Netty) and future log statements may embed
 * connection URIs, bearer tokens, or secret key/value pairs. Apply this to every string field
 * emitted by [JsonLogLayout] (message, MDC, exception messages, stacktrace lines).
 */
object LogRedactor {
    private const val REDACTED = "[REDACTED]"

    private val jwtRegex = Regex("""\beyJ[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]{4,}\.[A-Za-z0-9_-]*""")
    private val bearerRegex = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]+""")
    private val emailRegex = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val httpUrlRegex = Regex("""(?i)https?://[^\s"'<>]+""")
    private val dbUrlRegex = Regex("""(?i)(?:jdbc:)?postgres(?:ql)?://[^\s"'<>\\]+""")
    // Bounded scheme/userinfo lengths avoid quadratic backtracking on long non-URL tokens.
    private val uriCredentialsRegex = Regex(
        """(?i)\b([a-z][a-z0-9+.-]{0,20}://[^/\s:@\\]{0,128}:)[^@\s\\]+@""",
    )
    private val queryPasswordRegex = Regex(
        """(?i)([?&](?:password|passwd|pwd|secret|token|key)=)[^&\s"'\\]+""",
    )
    private val clerkSecretRegex = Regex("""\bsk_(?:live|test)_[A-Za-z0-9_-]+""")
    private val secretKeyRegex = Regex(
        """(?i)(\\?["']?)([A-Za-z0-9_.-]{0,80}(?:password|passwd|pwd|secret|token|authorization|api[_-]?key|database_url|access[_-]?key|credential|private[_-]?key|cookie)[A-Za-z0-9_.-]{0,80})(\\?["']?\s*[=:]\s*)""",
    )
    private val anyKeyRegex = Regex("""[A-Za-z0-9_.-]+\\?["']?\s*[=:]""")

    fun redact(value: String): String {
        if (value.isEmpty()) return value
        var out = value
        out = jwtRegex.replace(out, REDACTED)
        out = bearerRegex.replace(out, "Bearer $REDACTED")
        out = clerkSecretRegex.replace(out, REDACTED)
        out = httpUrlRegex.replace(out, REDACTED)
        out = dbUrlRegex.replace(out, REDACTED)
        out = uriCredentialsRegex.replace(out) { match ->
            match.groupValues[1] + REDACTED + "@"
        }
        out = emailRegex.replace(out, REDACTED)
        out = queryPasswordRegex.replace(out) { match ->
            match.groupValues[1] + REDACTED
        }
        return redactKeyValues(out)
    }

    private fun redactKeyValues(input: String): String {
        val out = StringBuilder(input.length)
        var last = 0
        var searchFrom = 0
        while (searchFrom < input.length) {
            val match = secretKeyRegex.find(input, searchFrom) ?: break
            val valueStart = match.range.last + 1
            if (valueStart > input.length) break
            out.append(input, last, valueStart)
            val valueEnd: Int
            if (valueStart >= input.length) {
                valueEnd = valueStart
            } else {
                val first = input[valueStart]
                when {
                    first == '"' || first == '\'' -> {
                        var i = valueStart + 1
                        while (i < input.length) {
                            val c = input[i]
                            if (c == '\\' && i + 1 < input.length) {
                                i += 2
                                continue
                            }
                            if (c == first) break
                            i++
                        }
                        val closed = i < input.length && input[i] == first
                        out.append(first).append(REDACTED)
                        if (closed) out.append(first)
                        valueEnd = if (closed) i + 1 else i
                    }
                    first == '\\' && valueStart + 1 < input.length &&
                        (input[valueStart + 1] == '"' || input[valueStart + 1] == '\'') -> {
                        val quote = input[valueStart + 1]
                        var i = valueStart + 2
                        while (i < input.length) {
                            if (input[i] == '\\' && i + 1 < input.length && input[i + 1] == quote) break
                            i++
                        }
                        val closed = i + 1 < input.length && input[i] == '\\' && input[i + 1] == quote
                        out.append('\\').append(quote).append(REDACTED)
                        if (closed) out.append('\\').append(quote)
                        valueEnd = if (closed) i + 2 else i
                    }
                    else -> {
                        var i = valueStart
                        while (i < input.length) {
                            val c = input[i]
                            if (c == ',' || c == ';' || c == '\n' || c == '\r' || c == '}') break
                            if ((c == ' ' || c == '\t') && looksLikeNextKey(input, i + 1)) break
                            i++
                        }
                        out.append(REDACTED)
                        valueEnd = i
                    }
                }
            }
            last = valueEnd
            searchFrom = if (valueEnd > match.range.first) valueEnd else valueStart + 1
        }
        out.append(input, last, input.length)
        return out.toString()
    }

    private fun looksLikeNextKey(input: String, start: Int): Boolean {
        var pos = start
        while (pos < input.length && (input[pos] == ' ' || input[pos] == '\t')) pos++
        if (pos >= input.length) return false
        val match = anyKeyRegex.matchAt(input, pos) ?: return false
        return match.range.last >= pos
    }
}
