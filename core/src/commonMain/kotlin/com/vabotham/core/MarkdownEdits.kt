package com.vabotham.core

/** Result of a Markdown toolbar edit: new text plus the resulting selection. */
data class MarkdownEditResult(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
)

/** Result of resolving the Link toolbar action against the current text selection. */
sealed interface MarkdownLinkTarget {
    /** Selection does not overlap link/image syntax: insert a new inline link. */
    data object NewLink : MarkdownLinkTarget

    /** Selection/cursor overlaps reference-link or image syntax, or spans outside a link. */
    data object Blocked : MarkdownLinkTarget

    /** Selection/cursor resolves to one existing inline link that can edit its destination. */
    data class ExistingInlineLink(
        val spanStart: Int,
        val spanEnd: Int,
        val labelStart: Int,
        val labelEnd: Int,
        val destinationStart: Int,
        val destinationEnd: Int,
        val destinationInAngleBrackets: Boolean,
        val titleStart: Int?,
        val titleEnd: Int?,
    ) : MarkdownLinkTarget
}

/**
 * Pure Markdown source-editing helpers shared by Android and Desktop toolbars, plus unit tests in
 * core. No Compose, parser, or platform dependencies.
 */
object MarkdownEdits {
    private val HEADING_RE = Regex("^#{1,6}\\s+")
    private val LIST_OR_BULLET_RE = Regex("^(\\s*)([-*+]|\\d+\\.)\\s+")
    private val BULLET_RE = Regex("^[-*+]\\s+")
    private val NUMBERED_RE = Regex("^\\d+\\.\\s+")
    private val QUOTE_PREFIX_RE = Regex("^>\\s?")
    private val INLINE_HEADING_RE = Regex("^(#{1,3})\\s+")
    private val EXPLICIT_HTTP_RE = Regex("^(https?)://", RegexOption.IGNORE_CASE)
    private val UNORDERED_LIST_PREFIX_RE = Regex("^([-*+])[ \\t]+")
    private val ORDERED_LIST_PREFIX_RE = Regex("^([0-9]+)\\.[ \\t]+")

    private data class Block(
        val text: String,
        val start: Int,
        val end: Int,
        val hadSelection: Boolean,
        val lineStart: Int,
        val lineEnd: Int,
        val lines: List<String>,
    )

    private data class MarkerRun(
        val char: Char,
        val start: Int,
        val end: Int,
    ) {
        val length: Int get() = end - start
    }

    private data class ScannedInlineLink(
        val spanStart: Int,
        val spanEnd: Int,
        val labelStart: Int,
        val labelEnd: Int,
        val destinationStart: Int,
        val destinationEnd: Int,
        val destinationInAngleBrackets: Boolean,
        val titleStart: Int?,
        val titleEnd: Int?,
    )

    private data class ProtectedSpan(
        val start: Int,
        val end: Int,
        val inline: ScannedInlineLink? = null,
    )

    private const val ASCII_PUNCTUATION = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"

    /** CommonMark-style raw-source reference label normalization (backslash punctuation unescaped). */
    fun normalizeReferenceLabel(label: String): String = normalizeReferenceLabel(label, unescape = true)

    /** Content-only normalization for parser-provided labels that are already unescaped. */
    fun normalizeReferenceLabelContent(label: String): String = normalizeReferenceLabel(label, unescape = false)

    private fun normalizeReferenceLabel(label: String, unescape: Boolean): String {
        val unescaped = buildString {
            var i = 0
            while (i < label.length) {
                val ch = label[i]
                if (unescape && ch == '\\' && i + 1 < label.length && label[i + 1] in ASCII_PUNCTUATION) {
                    append(label[i + 1])
                    i += 2
                } else {
                    append(ch)
                    i++
                }
            }
        }
        return unescaped.trim().replace(Regex("\\s+"), " ").lowercase()
    }

    /**
     * Normalizes user-entered URLs; returns null unless the final URL is a valid http(s) URL.
     * Surrounding whitespace is trimmed; internal whitespace/control chars and backslashes are rejected.
     */
    fun normalizeHttpUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it <= ' ' || it == '\u007F' || it == '\\' }) return null

        val explicit = EXPLICIT_HTTP_RE.find(trimmed)
        if (explicit != null) {
            val authorityAndPath = trimmed.substring(explicit.range.last + 1)
            return if (validateAuthorityAndRest(authorityAndPath)) trimmed else null
        }

        val schemeless = parseSchemelessHostAndRest(trimmed) ?: return null
        return "https://$schemeless"
    }

    /**
     * Markdown link-dialog destination validation: [normalizeHttpUrl] plus balanced parentheses
     * (required for raw `[label](destination)` insertion/replacement).
     */
    fun normalizeMarkdownLinkDestination(raw: String): String? {
        val normalized = normalizeHttpUrl(raw) ?: return null
        return normalized.takeIf { hasBalancedParentheses(it) }
    }

    fun hasBalancedParentheses(value: String): Boolean {
        var depth = 0
        for (ch in value) {
            when (ch) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth < 0) return false
                }
            }
        }
        return depth == 0
    }

    private fun validateAuthorityAndRest(authorityAndRest: String): Boolean {
        if (authorityAndRest.isEmpty()) return false
        val authorityEnd = authorityAndRest.indexOfFirst { it == '/' || it == '?' || it == '#' }
            .let { if (it < 0) authorityAndRest.length else it }
        val authority = authorityAndRest.substring(0, authorityEnd)
        if (authority.isEmpty() || authority.contains('@')) return false
        return isValidAuthority(authority, requireSchemelessStyleHost = false)
    }

    private fun parseSchemelessHostAndRest(trimmed: String): String? {
        if (trimmed.startsWith("/") || trimmed.startsWith("?") || trimmed.startsWith("#") || trimmed.startsWith("\\")) {
            return null
        }
        val authorityEnd = trimmed.indexOfFirst { it == '/' || it == '?' || it == '#' }
            .let { if (it < 0) trimmed.length else it }
        val authority = trimmed.substring(0, authorityEnd)
        if (authority.isEmpty() || authority.contains('@')) return null
        if (!isValidAuthority(authority, requireSchemelessStyleHost = true)) return null
        return trimmed
    }

    private fun isValidAuthority(authority: String, requireSchemelessStyleHost: Boolean): Boolean {
        val host: String
        val port: String?
        if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close <= 1) return false
            host = authority.substring(0, close + 1)
            val remainder = authority.substring(close + 1)
            if (remainder.isEmpty()) {
                port = null
            } else if (remainder.startsWith(":")) {
                port = remainder.substring(1)
            } else {
                return false
            }
            val inner = host.substring(1, host.length - 1)
            if (!isValidIpv6(inner)) return false
        } else {
            if (authority.count { it == ':' } > 1) return false
            val colon = authority.indexOf(':')
            if (colon >= 0) {
                host = authority.substring(0, colon)
                port = authority.substring(colon + 1)
            } else {
                host = authority
                port = null
            }
            if (host.isEmpty() || !isValidHostname(host)) return false
            if (requireSchemelessStyleHost && !host.equals("localhost", ignoreCase = true) && !host.contains('.')) return false
        }
        if (port != null) {
            if (port.isEmpty() || port.length > 5 || port.any { !it.isDigit() }) return false
            val number = port.toIntOrNull() ?: return false
            if (number !in 1..65535) return false
        }
        return true
    }

    private fun isValidIpv6(inner: String): Boolean {
        if (inner.isEmpty() || inner.contains('%')) return false
        val compressionParts = inner.split("::")
        if (compressionParts.size > 2) return false
        val hasCompression = compressionParts.size == 2
        val leftParts = if (hasCompression) compressionParts[0] else inner
        val rightParts = if (hasCompression) compressionParts[1] else ""

        fun parseGroups(part: String, allowIpv4AtEnd: Boolean): Int? {
            if (part.isEmpty()) return 0
            val groups = part.split(':')
            var count = 0
            groups.forEachIndexed { index, group ->
                if (group.isEmpty()) return null
                if (allowIpv4AtEnd && index == groups.lastIndex && group.contains('.')) {
                    val octets = group.split('.')
                    if (octets.size != 4) return null
                    for (octet in octets) {
                        if (octet.isEmpty() || octet.length > 3 || octet.any { !it.isDigit() }) return null
                        val value = octet.toIntOrNull() ?: return null
                        if (value !in 0..255) return null
                    }
                    count += 2
                    return@forEachIndexed
                }
                if (group.length !in 1..4 || group.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
                    return null
                }
                count++
            }
            return count
        }

        if (!hasCompression) {
            val leftGroups = parseGroups(leftParts, allowIpv4AtEnd = true) ?: return false
            return leftGroups == 8
        }
        val leftGroups = parseGroups(leftParts, allowIpv4AtEnd = false) ?: return false
        val rightGroups = parseGroups(rightParts, allowIpv4AtEnd = true) ?: return false
        return leftGroups + rightGroups < 8
    }

    private fun isValidHostname(host: String): Boolean {
        if (host.isEmpty() || host.length > 253 || host.startsWith('.') || host.endsWith('.') || host.contains("..")) {
            return false
        }
        val labels = host.split('.')
        for (label in labels) {
            if (label.isEmpty() || label.length > 63) return false
            if (label.first() == '-' || label.last() == '-') return false
            for (ch in label) {
                if (ch == '_') return false
                if (!(ch.isLetterOrDigit() || ch == '-')) return false
            }
        }
        if (labels.all { label -> label.all { it in '0'..'9' } }) {
            if (labels.size != 4) return false
            for (label in labels) {
                val octet = label.toIntOrNull() ?: return false
                if (octet !in 0..255) return false
            }
        }
        return true
    }

    private fun normalizedBounds(text: String, start: Int, end: Int): Pair<Int, Int> {
        val a = start.coerceIn(0, text.length)
        val b = end.coerceIn(0, text.length)
        return if (a <= b) a to b else b to a
    }

    private fun selectedBlock(text: String, selStart: Int, selEnd: Int): Block {
        val (start, end) = normalizedBounds(text, selStart, selEnd)
        val effectiveEnd = if (end > start && end > 0 && text[end - 1] == '\n') end - 1 else end
        val lineStart = if (start == 0) 0 else {
            val prevNl = text.lastIndexOf('\n', start - 1)
            if (prevNl < 0) 0 else prevNl + 1
        }
        val nextNl = if (effectiveEnd >= text.length) -1 else text.indexOf('\n', effectiveEnd)
        val lineEnd = if (nextNl < 0) text.length else nextNl
        val block = text.substring(lineStart, lineEnd)
        return Block(
            text = text,
            start = start,
            end = end,
            hadSelection = end > start,
            lineStart = lineStart,
            lineEnd = lineEnd,
            lines = block.split('\n'),
        )
    }

    private fun transformLines(
        text: String,
        selStart: Int,
        selEnd: Int,
        transform: (line: String, index: Int, lines: List<String>) -> String,
    ): MarkdownEditResult {
        val b = selectedBlock(text, selStart, selEnd)
        val newLines = b.lines.mapIndexed { idx, line -> transform(line, idx, b.lines) }
        val newBlock = newLines.joinToString("\n")
        val newText = b.text.substring(0, b.lineStart) + newBlock + b.text.substring(b.lineEnd)
        val resultStart: Int
        val resultEnd: Int
        if (b.hadSelection) {
            resultStart = b.lineStart
            resultEnd = b.lineStart + newBlock.length
        } else {
            resultStart = b.lineStart + newBlock.length
            resultEnd = resultStart
        }
        return MarkdownEditResult(newText, resultStart, resultEnd)
    }

    /** Legacy raw wrap helper retained for callers/tests: wraps selection or inserts placeholder. */
    fun wrap(
        text: String,
        selStart: Int,
        selEnd: Int,
        prefix: String,
        suffix: String,
        placeholder: String,
    ): MarkdownEditResult {
        val (start, end) = normalizedBounds(text, selStart, selEnd)
        val selected = text.substring(start, end)
        val content = selected.ifEmpty { placeholder }
        val newText = text.substring(0, start) + prefix + content + suffix + text.substring(end)
        val newStart = start + prefix.length
        return MarkdownEditResult(newText, newStart, newStart + content.length)
    }

    /** Toggle Bold (`**`/`__`) with marker-run-aware wrapping/unwrapping. */
    fun toggleBold(text: String, selStart: Int, selEnd: Int, placeholder: String): MarkdownEditResult? =
        toggleInlineStyle(text, selStart, selEnd, StyleSpec.Bold, placeholder)

    /** Toggle Italic (`*`/`_`) with marker-run-aware wrapping/unwrapping. */
    fun toggleItalic(text: String, selStart: Int, selEnd: Int, placeholder: String): MarkdownEditResult? =
        toggleInlineStyle(text, selStart, selEnd, StyleSpec.Italic, placeholder)

    /** Toggle Strikethrough (`~~`) with marker-run-aware wrapping/unwrapping. */
    fun toggleStrikethrough(text: String, selStart: Int, selEnd: Int, placeholder: String): MarkdownEditResult? =
        toggleInlineStyle(text, selStart, selEnd, StyleSpec.Strike, placeholder)

    /** Toggle inline code (single backtick) with marker-run-aware wrapping/unwrapping. */
    fun toggleInlineCode(text: String, selStart: Int, selEnd: Int, placeholder: String): MarkdownEditResult? =
        toggleInlineStyle(text, selStart, selEnd, StyleSpec.InlineCode, placeholder)

    private enum class StyleSpec(val markerChars: Set<Char>, val canonical: String, val width: Int) {
        Bold(setOf('*', '_'), "**", 2),
        Italic(setOf('*', '_'), "*", 1),
        Strike(setOf('~'), "~~", 2),
        InlineCode(setOf('`'), "`", 1),
    }

    private fun toggleInlineStyle(
        text: String,
        selStart: Int,
        selEnd: Int,
        style: StyleSpec,
        placeholder: String,
    ): MarkdownEditResult? {
        val (start, end) = normalizedBounds(text, selStart, selEnd)
        if (overlapsLinkOrImageSpan(text, start, end)) return null
        if (start == end) {
            return wrap(text, start, end, style.canonical, style.canonical, placeholder)
        }
        val selected = text.substring(start, end)

        val leftInsideChar = if (text[start] in style.markerChars) text[start] else null
        val rightInsideChar = if (text[end - 1] in style.markerChars) text[end - 1] else null
        val hasInsideStart = leftInsideChar != null
        val hasInsideEnd = rightInsideChar != null

        if (hasInsideStart != hasInsideEnd) return null

        val useInsideRuns = hasInsideStart
        if (useInsideRuns) {
            if (start > 0 && text[start - 1] == leftInsideChar) return null
            if (end < text.length && text[end] == rightInsideChar) return null
        } else {
            // Selection starts/ends with non-marker content; reject adjacency to only one external marker.
            val leftOutside = runBefore(text, start, style.markerChars)
            val rightOutside = runAfter(text, end, style.markerChars)
            if ((leftOutside != null) != (rightOutside != null)) return null
        }

        val leftRun: MarkerRun?
        val rightRun: MarkerRun?
        if (useInsideRuns) {
            leftRun = runAtStart(text, start, style.markerChars)
            rightRun = runAtEnd(text, end, style.markerChars)
        } else {
            leftRun = runBefore(text, start, style.markerChars)
            rightRun = runAfter(text, end, style.markerChars)
        }

        if (leftRun == null && rightRun == null) {
            // Strict subset inside an existing same-style span is a no-op.
            if (!useInsideRuns && isInsideExistingStyleSpan(text, start, end, style)) return null
            return wrap(text, start, end, style.canonical, style.canonical, placeholder)
        }
        if (leftRun == null || rightRun == null) return null
        if (leftRun.char != rightRun.char) return null

        val action = when (style) {
            StyleSpec.Bold -> when {
                leftRun.length >= 2 && rightRun.length >= 2 -> ToggleAction.Unwrap
                leftRun.length == 1 && rightRun.length == 1 -> ToggleAction.Wrap
                else -> ToggleAction.NoOp
            }
            StyleSpec.Italic -> when {
                leftRun.length == rightRun.length && leftRun.length % 2 == 1 -> ToggleAction.Unwrap
                leftRun.length == rightRun.length && leftRun.length % 2 == 0 -> ToggleAction.Wrap
                else -> ToggleAction.NoOp
            }
            StyleSpec.Strike -> if (leftRun.length == 2 && rightRun.length == 2) ToggleAction.Unwrap else ToggleAction.NoOp
            StyleSpec.InlineCode -> if (leftRun.length == 1 && rightRun.length == 1) ToggleAction.Unwrap else ToggleAction.NoOp
        }
        return when (action) {
            ToggleAction.NoOp -> null
            ToggleAction.Wrap -> wrap(text, start, end, style.canonical, style.canonical, placeholder)
            ToggleAction.Unwrap -> {
                val markerLen = style.width
                if (useInsideRuns) {
                    if (end - start <= markerLen * 2) return null
                    val inner = text.substring(start + markerLen, end - markerLen)
                    val newText = text.substring(0, start) + inner + text.substring(end)
                    MarkdownEditResult(newText, start, start + inner.length)
                } else {
                    if (start < markerLen || end + markerLen > text.length) return null
                    val newStart = start - markerLen
                    val newEnd = end - markerLen
                    val newText = text.substring(0, newStart) + selected + text.substring(end + markerLen)
                    MarkdownEditResult(newText, newStart, newEnd)
                }
            }
        }
    }

    private enum class ToggleAction { Wrap, Unwrap, NoOp }

    private fun runAtStart(text: String, index: Int, chars: Set<Char>): MarkerRun? {
        val ch = text.getOrNull(index) ?: return null
        if (ch !in chars) return null
        var end = index
        while (end < text.length && text[end] == ch) end++
        return MarkerRun(ch, index, end)
    }

    private fun runAtEnd(text: String, endExclusive: Int, chars: Set<Char>): MarkerRun? {
        val ch = text.getOrNull(endExclusive - 1) ?: return null
        if (ch !in chars) return null
        var start = endExclusive - 1
        while (start > 0 && text[start - 1] == ch) start--
        return MarkerRun(ch, start, endExclusive)
    }

    private fun runBefore(text: String, index: Int, chars: Set<Char>): MarkerRun? {
        if (index <= 0) return null
        val ch = text[index - 1]
        if (ch !in chars) return null
        var start = index - 1
        while (start > 0 && text[start - 1] == ch) start--
        return MarkerRun(ch, start, index)
    }

    private fun runAfter(text: String, index: Int, chars: Set<Char>): MarkerRun? {
        if (index >= text.length) return null
        val ch = text[index]
        if (ch !in chars) return null
        var end = index
        while (end < text.length && text[end] == ch) end++
        return MarkerRun(ch, index, end)
    }

    private fun isInsideExistingStyleSpan(
        text: String,
        start: Int,
        end: Int,
        style: StyleSpec,
    ): Boolean {
        val left = findNearestRunLeft(text, start, style.markerChars) ?: return false
        val right = findNearestRunRight(text, end, style.markerChars) ?: return false
        if (left.char != right.char) return false
        val looksLikeStyleMarkers = when (style) {
            StyleSpec.Bold -> left.length >= 2 && right.length >= 2
            StyleSpec.Italic -> left.length == right.length && left.length % 2 == 1
            StyleSpec.Strike -> left.length == 2 && right.length == 2
            StyleSpec.InlineCode -> left.length == 1 && right.length == 1
        }
        if (!looksLikeStyleMarkers) return false
        val innerStart = left.end
        val innerEnd = right.start
        if (start < innerStart || end > innerEnd) return false
        if (start == innerStart && end == innerEnd) return false
        // Avoid treating the closing delimiter of one span and the opening delimiter of a
        // later unrelated span as enclosing the selected plain text between them.
        val openingRunFollowedByContent = innerStart < text.length && !text[innerStart].isWhitespace()
        val closingRunPrecededByContent = innerEnd > 0 && !text[innerEnd - 1].isWhitespace()
        return openingRunFollowedByContent && closingRunPrecededByContent
    }

    private fun findNearestRunLeft(text: String, index: Int, chars: Set<Char>): MarkerRun? {
        var i = index - 1
        while (i >= 0) {
            val ch = text[i]
            if (ch in chars) {
                var start = i
                while (start > 0 && text[start - 1] == ch) start--
                return MarkerRun(ch, start, i + 1)
            }
            i--
        }
        return null
    }

    private fun findNearestRunRight(text: String, index: Int, chars: Set<Char>): MarkerRun? {
        var i = index
        while (i < text.length) {
            val ch = text[i]
            if (ch in chars) {
                var end = i
                while (end < text.length && text[end] == ch) end++
                return MarkerRun(ch, i, end)
            }
            i++
        }
        return null
    }

    /** Applies/toggles a heading level (0 = Body strips existing heading prefixes). */
    fun heading(text: String, selStart: Int, selEnd: Int, level: Int): MarkdownEditResult {
        val lvl = level.coerceIn(0, 3)
        val b = selectedBlock(text, selStart, selEnd)
        val nonBlank = b.lines.filter { it.isNotBlank() }
        val prefix = if (lvl > 0) "#".repeat(lvl) + " " else ""
        val allHave = lvl > 0 && nonBlank.isNotEmpty() && nonBlank.all { it.startsWith(prefix) }
        return transformLines(text, selStart, selEnd) { line, _, lines ->
            val stripped = line.replace(HEADING_RE, "")
            when {
                lvl == 0 || allHave -> stripped
                line.isBlank() && lines.size > 1 -> line
                else -> prefix + stripped
            }
        }
    }

    /** Applies/toggles bullet list prefixes across selected lines. */
    fun bulletList(text: String, selStart: Int, selEnd: Int): MarkdownEditResult {
        val b = selectedBlock(text, selStart, selEnd)
        val nonBlank = b.lines.filter { it.isNotBlank() }
        val allHave = nonBlank.isNotEmpty() && nonBlank.all { BULLET_RE.containsMatchIn(it) }
        return transformLines(text, selStart, selEnd) { line, _, lines ->
            val stripped = line.replace(LIST_OR_BULLET_RE, "\$1")
            when {
                allHave -> stripped
                line.isBlank() && lines.size > 1 -> line
                else -> "- $stripped"
            }
        }
    }

    /** Applies/toggles numbered list prefixes (renumbering sequentially) across selected lines. */
    fun numberedList(text: String, selStart: Int, selEnd: Int): MarkdownEditResult {
        val b = selectedBlock(text, selStart, selEnd)
        val nonBlank = b.lines.filter { it.isNotBlank() }
        val allHave = nonBlank.isNotEmpty() && nonBlank.all { NUMBERED_RE.containsMatchIn(it) }
        var counter = 0
        return transformLines(text, selStart, selEnd) { line, _, lines ->
            val stripped = line.replace(LIST_OR_BULLET_RE, "\$1")
            when {
                allHave -> stripped
                line.isBlank() && lines.size > 1 -> line
                else -> {
                    counter += 1
                    "$counter. $stripped"
                }
            }
        }
    }

    /** Applies/toggles `> ` quote prefixes across selected lines. */
    fun quote(text: String, selStart: Int, selEnd: Int): MarkdownEditResult {
        val b = selectedBlock(text, selStart, selEnd)
        val nonBlank = b.lines.filter { it.isNotBlank() }
        val allHave = nonBlank.isNotEmpty() && nonBlank.all { it.startsWith("> ") }
        return transformLines(text, selStart, selEnd) { line, _, lines ->
            when {
                allHave -> line.replace(QUOTE_PREFIX_RE, "")
                line.isBlank() && lines.size > 1 -> line
                else -> "> $line"
            }
        }
    }

    /** Inserts `[label](url)`; returns null when the URL is not a valid Markdown link destination. */
    fun link(
        text: String,
        selStart: Int,
        selEnd: Int,
        rawUrl: String,
        defaultLabel: String = "link text",
    ): MarkdownEditResult? {
        val url = normalizeMarkdownLinkDestination(rawUrl) ?: return null
        val (start, end) = normalizedBounds(text, selStart, selEnd)
        val selected = text.substring(start, end)
        val label = selected.ifEmpty { defaultLabel }
        val replacement = "[$label]($url)"
        val newText = text.substring(0, start) + replacement + text.substring(end)
        return MarkdownEditResult(newText, start + 1, start + 1 + label.length)
    }

    /**
     * Resolves Link toolbar action selection: edit one existing inline link, block reference/image
     * or spanning selections, or allow new inline link insertion.
     */
    fun linkTarget(text: String, selStart: Int, selEnd: Int): MarkdownLinkTarget {
        val (start, end) = normalizedBounds(text, selStart, selEnd)
        val spans = scanProtectedSpans(text)
        val overlapping = spans.filter { span ->
            if (start == end) start >= span.start && start < span.end
            else span.start < end && span.end > start
        }
        if (overlapping.isEmpty()) return MarkdownLinkTarget.NewLink
        if (overlapping.size > 1) return MarkdownLinkTarget.Blocked
        val span = overlapping.single()
        val inline = span.inline ?: return MarkdownLinkTarget.Blocked
        if (start != end && (start < span.start || end > span.end)) return MarkdownLinkTarget.Blocked
        return MarkdownLinkTarget.ExistingInlineLink(
            spanStart = span.start,
            spanEnd = span.end,
            labelStart = inline.labelStart,
            labelEnd = inline.labelEnd,
            destinationStart = inline.destinationStart,
            destinationEnd = inline.destinationEnd,
            destinationInAngleBrackets = inline.destinationInAngleBrackets,
            titleStart = inline.titleStart,
            titleEnd = inline.titleEnd,
        )
    }

    /** Edits only an existing inline link's destination, preserving label/title verbatim. */
    fun editLinkDestination(
        text: String,
        link: MarkdownLinkTarget.ExistingInlineLink,
        rawUrl: String,
    ): MarkdownEditResult? {
        val url = normalizeMarkdownLinkDestination(rawUrl) ?: return null
        if (link.destinationStart < 0 || link.destinationEnd > text.length || link.destinationStart > link.destinationEnd) {
            return null
        }
        if (link.destinationInAngleBrackets && (url.contains('<') || url.contains('>'))) return null
        val newText = text.substring(0, link.destinationStart) + url + text.substring(link.destinationEnd)
        val delta = url.length - (link.destinationEnd - link.destinationStart)
        val newSpanEnd = link.spanEnd + delta
        return MarkdownEditResult(newText, link.spanStart, newSpanEnd.coerceAtMost(newText.length))
    }

    /** Destination text to prefill the link dialog for an existing inline link. */
    fun linkDestinationText(text: String, link: MarkdownLinkTarget.ExistingInlineLink): String {
        if (link.destinationStart < 0 || link.destinationEnd > text.length || link.destinationStart > link.destinationEnd) {
            return ""
        }
        return text.substring(link.destinationStart, link.destinationEnd)
    }

    private fun overlapsLinkOrImageSpan(text: String, start: Int, end: Int): Boolean =
        scanProtectedSpans(text).any { span ->
            if (start == end) start >= span.start && start < span.end
            else span.start < end && span.end > start
        }

    private fun scanProtectedSpans(text: String): List<ProtectedSpan> {
        val definitions = collectReferenceDefinitions(text)
        val out = mutableListOf<ProtectedSpan>()
        scanProtectedRange(text, 0, text.length, definitions, out)
        return out.sortedWith(compareBy({ it.start }, { it.end }))
    }

    private fun collectReferenceDefinitions(text: String): Set<String> {
        val labels = mutableSetOf<String>()
        val lines = text.split('\n')
        var fenceChar: Char? = null
        var fenceLength = 0
        var lineIndex = 0
        while (lineIndex < lines.size) {
            val rawLine = lines[lineIndex]
            var leadingSpaces = 0
            while (leadingSpaces < rawLine.length && rawLine[leadingSpaces] == ' ') leadingSpaces++
            if (leadingSpaces <= 3) {
                val markerChar = rawLine.getOrNull(leadingSpaces)
                if (markerChar == '`' || markerChar == '~') {
                    var fenceEnd = leadingSpaces
                    while (fenceEnd < rawLine.length && rawLine[fenceEnd] == markerChar) fenceEnd++
                    val count = fenceEnd - leadingSpaces
                    val rest = rawLine.substring(fenceEnd)
                    if (fenceChar == null) {
                        if (count >= 3 && !(markerChar == '`' && rest.contains('`'))) {
                            fenceChar = markerChar
                            fenceLength = count
                            lineIndex++
                            continue
                        }
                    } else if (markerChar == fenceChar && count >= fenceLength && rest.isBlank()) {
                        fenceChar = null
                        fenceLength = 0
                        lineIndex++
                        continue
                    }
                }
            }
            if (fenceChar != null) {
                lineIndex++
                continue
            }
            val candidate = stripBlockQuoteMarkers(stripLeadingSpacesUpTo3(rawLine))
            val parsed = parseReferenceDefinitionPrefix(candidate)
            if (parsed != null) {
                val (label, restAfterColon) = parsed
                val hasDestination = restAfterColon.isNotBlank() || lines.getOrNull(lineIndex + 1)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() && !it.startsWith("[") } != null
                if (hasDestination) labels += normalizeReferenceLabel(label)
            }
            lineIndex++
        }
        return labels
    }

    private fun parseReferenceDefinitionPrefix(line: String): Pair<String, String>? {
        if (!line.startsWith("[") || line.startsWith("![")) return null
        var depth = 0
        var i = 0
        while (i < line.length) {
            val current = line[i]
            if (current == '\\') {
                i += 2
                continue
            }
            when (current) {
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) {
                        if (i + 1 >= line.length || line[i + 1] != ':') return null
                        val label = line.substring(1, i)
                        if (label.isBlank()) return null
                        return label to line.substring(i + 2)
                    }
                }
            }
            i++
        }
        return null
    }

    private fun stripLeadingSpacesUpTo3(line: String): String {
        var index = 0
        while (index < line.length && index < 3 && line[index] == ' ') index++
        return line.substring(index)
    }

    private fun stripBlockQuoteMarkers(line: String): String {
        var current = line
        repeat(16) {
            if (!current.startsWith(">")) return current
            current = current.substring(1).let { if (it.startsWith(" ")) it.substring(1) else it }
        }
        return current
    }

    private fun scanProtectedRange(
        text: String,
        from: Int,
        to: Int,
        definitions: Set<String>,
        out: MutableList<ProtectedSpan>,
    ) {
        var i = from
        while (i < to) {
            val c = text[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == '`') {
                val run = countRun(text, i, to, '`')
                val close = findClosingBacktickRun(text, i + run, to, run)
                i = if (close >= 0) close + run else i + run
                continue
            }
            if (c == '!' && i + 1 < to && text[i + 1] == '[') {
                val inline = parseInlineLink(text, i + 1, to)
                if (inline != null) {
                    out += ProtectedSpan(i, inline.spanEnd)
                    i = inline.spanEnd
                    continue
                }
                val ref = parseReferenceLink(text, i + 1, to, definitions, requireDefinition = false)
                if (ref != null) {
                    out += ProtectedSpan(i, ref)
                    i = ref
                    continue
                }
            }
            if (c == '[') {
                val inline = parseInlineLink(text, i, to)
                if (inline != null) {
                    out += ProtectedSpan(
                        start = inline.spanStart,
                        end = inline.spanEnd,
                        inline = inline,
                    )
                    if (inline.labelEnd > inline.labelStart) {
                        scanProtectedRange(text, inline.labelStart, inline.labelEnd, definitions, out)
                    }
                    i = inline.spanEnd
                    continue
                }
                val ref = parseReferenceLink(text, i, to, definitions)
                if (ref != null) {
                    out += ProtectedSpan(i, ref)
                    i = ref
                    continue
                }
            }
            i++
        }
    }

    private fun countRun(text: String, start: Int, limit: Int, ch: Char): Int {
        var i = start
        while (i < limit && text[i] == ch) i++
        return i - start
    }

    private fun findClosingBacktickRun(text: String, start: Int, limit: Int, runLength: Int): Int {
        var i = start
        while (i < limit) {
            if (text[i] == '`') {
                val run = countRun(text, i, limit, '`')
                if (run == runLength) return i
                i += run
                continue
            }
            i++
        }
        return -1
    }

    private fun parseInlineLink(text: String, openBracket: Int, limit: Int): ScannedInlineLink? {
        if (openBracket < 0 || openBracket >= limit || text[openBracket] != '[') return null
        val labelClose = findMatchingBracket(text, openBracket, limit) ?: return null
        val openParen = labelClose + 1
        if (openParen >= limit || text[openParen] != '(') return null
        var i = openParen + 1
        i = skipSpaces(text, i, limit)
        if (i >= limit) return null

        var inAngles = false
        val destinationStart: Int
        val destinationEnd: Int
        if (text[i] == '<') {
            inAngles = true
            i++
            destinationStart = i
            var close = -1
            while (i < limit) {
                val ch = text[i]
                if (ch == '\\') {
                    i += 2
                    continue
                }
                if (ch == '\n' || ch == '\r') return null
                if (ch == '>') {
                    close = i
                    break
                }
                i++
            }
            if (close < 0) return null
            destinationEnd = close
            i = close + 1
        } else {
            destinationStart = i
            var depth = 0
            while (i < limit) {
                val ch = text[i]
                if (ch == '\\') {
                    i += 2
                    continue
                }
                if (ch.isWhitespace()) break
                if (ch == '(') {
                    depth++
                    i++
                    continue
                }
                if (ch == ')') {
                    if (depth == 0) break
                    depth--
                    i++
                    continue
                }
                i++
            }
            destinationEnd = i
            if (depth != 0) return null
        }

        i = skipSpaces(text, i, limit)
        var titleStart: Int? = null
        var titleEnd: Int? = null
        if (i < limit && text[i] != ')') {
            val opener = text[i]
            val closer = when (opener) {
                '"' -> '"'
                '\'' -> '\''
                '(' -> ')'
                else -> return null
            }
            titleStart = i + 1
            i++
            var found = false
            while (i < limit) {
                val ch = text[i]
                if (ch == '\\') {
                    i += 2
                    continue
                }
                if (ch == closer) {
                    titleEnd = i
                    i++
                    found = true
                    break
                }
                i++
            }
            if (!found) return null
            i = skipSpaces(text, i, limit)
        }
        if (i >= limit || text[i] != ')') return null
        val spanEnd = i + 1
        return ScannedInlineLink(
            spanStart = openBracket,
            spanEnd = spanEnd,
            labelStart = openBracket + 1,
            labelEnd = labelClose,
            destinationStart = destinationStart,
            destinationEnd = destinationEnd,
            destinationInAngleBrackets = inAngles,
            titleStart = titleStart,
            titleEnd = titleEnd,
        )
    }

    private fun skipSpaces(text: String, start: Int, limit: Int): Int {
        var i = start
        while (i < limit && (text[i] == ' ' || text[i] == '\t' || text[i] == '\n' || text[i] == '\r')) i++
        return i
    }

    private fun findMatchingBracket(text: String, open: Int, limit: Int): Int? {
        var depth = 0
        var i = open
        while (i < limit) {
            val ch = text[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            when (ch) {
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return null
    }

    private fun parseReferenceLink(
        text: String,
        openBracket: Int,
        limit: Int,
        definitions: Set<String>,
        requireDefinition: Boolean = true,
    ): Int? {
        val labelClose = findMatchingBracket(text, openBracket, limit) ?: return null
        val label = text.substring(openBracket + 1, labelClose)
        if (label.isBlank() && requireDefinition) return null
        val next = labelClose + 1
        if (next < limit && text[next] == '[') {
            var i = next + 1
            val refStart = i
            var hasUnescapedOpenBracket = false
            while (i < limit) {
                val ch = text[i]
                if (ch == '\\') {
                    i += 2
                    continue
                }
                if (ch == ']') {
                    if (hasUnescapedOpenBracket) return null
                    val refLabel = text.substring(refStart, i)
                    if (!requireDefinition) return i + 1
                    val effectiveLabel = normalizeReferenceLabel(refLabel.ifBlank { label })
                    return if (effectiveLabel in definitions) i + 1 else null
                }
                if (ch == '[') hasUnescapedOpenBracket = true
                i++
            }
            return null
        }
        // Inline destinations and definitions are not reference links.
        if (next < limit && (text[next] == '(' || text[next] == ':')) return null
        if (!requireDefinition) return labelClose + 1
        return if (normalizeReferenceLabel(label) in definitions) labelClose + 1 else null
    }

    /**
     * Enter-key list continuation helper with primitive params (no Compose types in core).
     * Returns null to pass the candidate new text through unchanged.
     */
    fun continueListOnNewline(
        oldText: String,
        oldSelStart: Int,
        oldSelEnd: Int,
        newText: String,
        newSelStart: Int,
        newSelEnd: Int,
    ): MarkdownEditResult? {
        if (oldSelStart != oldSelEnd) return null
        if (newSelStart != newSelEnd) return null
        val cursor = oldSelStart.coerceIn(0, oldText.length)
        if (newText.length != oldText.length + 1) return null
        if (newSelStart != cursor + 1) return null
        if (newText.getOrNull(cursor) != '\n') return null
        if (newText.substring(0, cursor) != oldText.substring(0, cursor)) return null
        if (newText.substring(cursor + 1) != oldText.substring(cursor)) return null

        val lineStart = if (cursor == 0) 0 else {
            val prev = oldText.lastIndexOf('\n', cursor - 1)
            if (prev < 0) 0 else prev + 1
        }
        if (isInsideFencedCodeBlock(oldText, lineStart)) return null
        val lineEnd = oldText.indexOf('\n', lineStart).let { if (it < 0) oldText.length else it }
        val line = oldText.substring(lineStart, lineEnd)
        val cursorInLine = cursor - lineStart

        val orderedMatch = ORDERED_LIST_PREFIX_RE.find(line)
        val unorderedMatch = UNORDERED_LIST_PREFIX_RE.find(line)
        val match = orderedMatch ?: unorderedMatch ?: return null
        if (match.range.first != 0) return null
        val prefixEnd = match.range.last + 1
        if (cursorInLine < prefixEnd) return null
        val contentAfterPrefix = line.substring(prefixEnd)

        if (contentAfterPrefix.isBlank()) {
            val newTextResult = oldText.substring(0, lineStart) + oldText.substring(lineStart + prefixEnd)
            return MarkdownEditResult(newTextResult, lineStart, lineStart)
        }

        val nextPrefix = if (orderedMatch != null) {
            val current = orderedMatch.groupValues[1].toLongOrNull() ?: return null
            if (current >= Int.MAX_VALUE) return null
            val next = current + 1
            "$next. "
        } else {
            val marker = unorderedMatch!!.groupValues[1]
            "$marker "
        }
        val newTextResult = oldText.substring(0, cursor) + "\n" + nextPrefix + oldText.substring(cursor)
        val newCursor = cursor + 1 + nextPrefix.length
        return MarkdownEditResult(newTextResult, newCursor, newCursor)
    }

    /** True when [index] (line start) lies inside an unclosed backtick/tilde fenced code block. */
    fun isInsideFencedCodeBlock(text: String, index: Int): Boolean {
        val limit = index.coerceIn(0, text.length)
        var openChar: Char? = null
        var openLength = 0
        var pos = 0
        while (pos < limit) {
            val end = text.indexOf('\n', pos).let { if (it < 0 || it > limit) limit else it }
            val line = text.substring(pos, end)
            var i = 0
            while (i < line.length && i < 3 && line[i] == ' ') i++
            if (i < line.length && (line[i] == '`' || line[i] == '~')) {
                val ch = line[i]
                var count = 0
                while (i + count < line.length && line[i + count] == ch) count++
                val rest = line.substring(i + count)
                if (openChar == null) {
                    if (count >= 3 && !(ch == '`' && rest.contains('`'))) {
                        openChar = ch
                        openLength = count
                    }
                } else if (ch == openChar && count >= openLength && rest.isBlank()) {
                    openChar = null
                    openLength = 0
                }
            }
            pos = if (end < limit) end + 1 else limit
        }
        return openChar != null
    }

    /** Heading level (1..3) at the cursor line, or null for Body text. */
    fun headingLevelAt(text: String, cursor: Int): Int? {
        val pos = cursor.coerceIn(0, text.length)
        val lineStart = if (pos == 0) 0 else {
            val prevNl = text.lastIndexOf('\n', pos - 1)
            if (prevNl < 0) 0 else prevNl + 1
        }
        val nextNl = text.indexOf('\n', pos)
        val lineEnd = if (nextNl < 0) text.length else nextNl
        val match = INLINE_HEADING_RE.find(text.substring(lineStart, lineEnd))
        return match?.groupValues?.get(1)?.length
    }

    /** Short label for the heading selector: Body / H1 / H2 / H3 at the cursor line. */
    fun headingLabelAt(text: String, cursor: Int): String {
        val level = headingLevelAt(text, cursor)
        return if (level != null) "H$level" else "Body"
    }
}
