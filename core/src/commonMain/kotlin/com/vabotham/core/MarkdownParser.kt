package com.vabotham.core

sealed interface MdBlock {
    data class Heading(val level: Int, val inlines: List<MdInline>) : MdBlock
    data class Paragraph(val inlines: List<MdInline>) : MdBlock
    data class Bullet(val inlines: List<MdInline>) : MdBlock
    data class Numbered(val marker: String, val inlines: List<MdInline>) : MdBlock
    data class Quote(val inlines: List<MdInline>) : MdBlock
}

sealed interface MdInline {
    data class Text(val value: String) : MdInline
    data class Bold(val children: List<MdInline>) : MdInline
    data class Italic(val children: List<MdInline>) : MdInline
    data class Strike(val children: List<MdInline>) : MdInline
    data class Code(val value: String) : MdInline
    data class Link(val children: List<MdInline>, val url: String) : MdInline
}

/**
 * Small, deterministic, XSS-safe Markdown parser (no raw HTML is ever interpreted) covering the
 * editor toolbar syntax: H1-H3, bold, italic, strikethrough, inline code, http(s) links, bullet
 * lists, numbered lists, and quotes.
 */
object MarkdownParser {
    private val HEADING_RE = Regex("^(#{1,3})\\s+(.*)$")
    private val QUOTE_RE = Regex("^\\s*>\\s?(.*)$")
    private val BULLET_RE = Regex("^\\s*[-*+]\\s+(.*)$")
    private val NUMBERED_RE = Regex("^\\s*(\\d+)\\.\\s+(.*)$")

    fun parseBlocks(markdown: String): List<MdBlock> {
        val blocks = mutableListOf<MdBlock>()
        val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n')
        normalized.split('\n').forEach { rawLine ->
            val line = rawLine.trimEnd()
            if (line.isBlank()) return@forEach
            HEADING_RE.matchEntire(line.trimStart())?.let { match ->
                blocks += MdBlock.Heading(match.groupValues[1].length, parseInlines(match.groupValues[2]))
                return@forEach
            }
            QUOTE_RE.matchEntire(line)?.let { match ->
                blocks += MdBlock.Quote(parseInlines(match.groupValues[1]))
                return@forEach
            }
            BULLET_RE.matchEntire(line)?.let { match ->
                blocks += MdBlock.Bullet(parseInlines(match.groupValues[1]))
                return@forEach
            }
            NUMBERED_RE.matchEntire(line)?.let { match ->
                blocks += MdBlock.Numbered(
                    marker = match.groupValues[1] + ".",
                    inlines = parseInlines(match.groupValues[2]),
                )
                return@forEach
            }
            blocks += MdBlock.Paragraph(parseInlines(line.trim()))
        }
        return blocks
    }

    fun parseInlines(text: String): List<MdInline> {
        val out = mutableListOf<MdInline>()
        val buffer = StringBuilder()
        var i = 0

        fun flush() {
            if (buffer.isNotEmpty()) {
                out += MdInline.Text(buffer.toString())
                buffer.clear()
            }
        }

        while (i < text.length) {
            val ch = text[i]
            if (ch == '`') {
                val close = text.indexOf('`', i + 1)
                if (close > i + 1) {
                    flush()
                    out += MdInline.Code(text.substring(i + 1, close))
                    i = close + 1
                    continue
                }
            }
            if (text.startsWith("**", i)) {
                val close = text.indexOf("**", i + 2)
                if (close > i + 2) {
                    flush()
                    out += MdInline.Bold(parseInlines(text.substring(i + 2, close)))
                    i = close + 2
                    continue
                }
            }
            if (text.startsWith("~~", i)) {
                val close = text.indexOf("~~", i + 2)
                if (close > i + 2) {
                    flush()
                    out += MdInline.Strike(parseInlines(text.substring(i + 2, close)))
                    i = close + 2
                    continue
                }
            }
            if (ch == '*') {
                val close = text.indexOf('*', i + 1)
                if (close > i + 1) {
                    flush()
                    out += MdInline.Italic(parseInlines(text.substring(i + 1, close)))
                    i = close + 1
                    continue
                }
            }
            if (ch == '[') {
                val closeLabel = text.indexOf(']', i + 1)
                if (closeLabel > i && closeLabel + 1 < text.length && text[closeLabel + 1] == '(') {
                    val closeUrl = text.indexOf(')', closeLabel + 2)
                    if (closeUrl > closeLabel + 2) {
                        val url = MarkdownEdits.normalizeHttpUrl(text.substring(closeLabel + 2, closeUrl))
                        if (url != null) {
                            flush()
                            out += MdInline.Link(parseInlines(text.substring(i + 1, closeLabel)), url)
                            i = closeUrl + 1
                            continue
                        }
                    }
                }
            }
            buffer.append(ch)
            i += 1
        }
        flush()
        return out
    }
}
