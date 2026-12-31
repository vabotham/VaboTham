package com.vabotham.core

/** Result of a Markdown toolbar edit: new text plus the resulting selection. */
data class MarkdownEditResult(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
)

/**
 * Pure Markdown source-editing helpers shared by the Android editor toolbar (and unit-tested in
 * CoreTests). Mirrors the desktop CardDrawer toolbar behavior: selection wrapping, line-prefix
 * toggles, and http/https-only link insertion.
 */
object MarkdownEdits {
    private val HEADING_RE = Regex("^#{1,6}\\s+")
    private val LIST_OR_BULLET_RE = Regex("^(\\s*)([-*+]|\\d+\\.)\\s+")
    private val BULLET_RE = Regex("^[-*+]\\s+")
    private val NUMBERED_RE = Regex("^\\d+\\.\\s+")
    private val QUOTE_PREFIX_RE = Regex("^>\\s?")
    private val INLINE_HEADING_RE = Regex("^(#{1,3})\\s+")
    private val URL_SCHEME_RE = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val HTTP_RE = Regex("^https?://", RegexOption.IGNORE_CASE)

    private data class Block(
        val text: String,
        val start: Int,
        val end: Int,
        val hadSelection: Boolean,
        val lineStart: Int,
        val lineEnd: Int,
        val lines: List<String>,
    )

    /** Normalizes user-entered URLs; returns null unless the final URL is http(s) with a host. */
    fun normalizeHttpUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val candidate = if (URL_SCHEME_RE.containsMatchIn(trimmed)) {
            if (!HTTP_RE.containsMatchIn(trimmed)) return null
            trimmed
        } else {
            "https://$trimmed"
        }
        val rest = HTTP_RE.replaceFirst(candidate, "")
        if (rest.isEmpty() || rest.any { it.isWhitespace() }) return null
        return candidate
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

    /** Wraps the selection (or inserts a selected placeholder) with prefix/suffix. */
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

    /** Inserts `[label](url)`; returns null when the URL is not a valid http(s) URL. */
    fun link(
        text: String,
        selStart: Int,
        selEnd: Int,
        rawUrl: String,
        defaultLabel: String = "link text",
    ): MarkdownEditResult? {
        val url = normalizeHttpUrl(rawUrl) ?: return null
        val (start, end) = normalizedBounds(text, selStart, selEnd)
        val selected = text.substring(start, end)
        val label = selected.ifEmpty { defaultLabel }
        val replacement = "[$label]($url)"
        val newText = text.substring(0, start) + replacement + text.substring(end)
        return MarkdownEditResult(newText, start + 1, start + 1 + label.length)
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
