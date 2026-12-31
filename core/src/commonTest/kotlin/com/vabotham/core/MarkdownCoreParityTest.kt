package com.vabotham.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkdownCoreParityTest {
    @Test
    fun markdownEditsAndUrls() {
        assertEquals("https://example.com/path", MarkdownEdits.normalizeHttpUrl("example.com/path"))
        assertEquals("http://example.com", MarkdownEdits.normalizeHttpUrl(" http://example.com "))
        assertEquals("HTTPS://Example.com", MarkdownEdits.normalizeHttpUrl("HTTPS://Example.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl(""))
        assertNull(MarkdownEdits.normalizeHttpUrl("javascript:alert(1)"))
        assertNull(MarkdownEdits.normalizeHttpUrl("ftp://example.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://"))

        val wrapped = MarkdownEdits.wrap("hello world", 6, 11, "**", "**", "bold text")
        assertEquals("hello **world**", wrapped.text)
        assertEquals(8, wrapped.selectionStart)
        assertEquals(13, wrapped.selectionEnd)
        assertEquals("see [docs](https://example.com)", MarkdownEdits.link("see docs", 4, 8, "example.com")!!.text)
        assertNull(MarkdownEdits.link("abc", 0, 0, "javascript:alert(1)"))
        assertEquals("## line one\n## line two", MarkdownEdits.heading("line one\nline two", 0, 17, 2).text)
        assertEquals("- a\n- b", MarkdownEdits.bulletList("a\nb", 0, 3).text)
        assertEquals("> x", MarkdownEdits.quote("x", 0, 1).text)
    }

    @Test
    fun markdownParserCoversToolbarSyntax() {
        val markdown = "# Title\n\n- **Bold** and *italic* with ~~gone~~ and `code` and [site](https://example.com)\n1. First\n> quoted\n### H3\n<b>not html</b>"
        val blocks = MarkdownParser.parseBlocks(markdown)
        assertEquals(6, blocks.size)
        assertTrue(blocks[0] is MdBlock.Heading)
        assertEquals(1, (blocks[0] as MdBlock.Heading).level)
        assertTrue(blocks[1] is MdBlock.Bullet)
        assertEquals(listOf(MdInline.Text("<b>not html</b>")), (blocks[5] as MdBlock.Paragraph).inlines)
        val linkInlines = MarkdownParser.parseInlines("[click](javascript:alert(1)) and [ok](example.com)")
        assertTrue(linkInlines.any { it is MdInline.Link && it.url == "https://example.com" })
        assertTrue(linkInlines.none { it is MdInline.Link && it.url.startsWith("javascript") })
    }
}
