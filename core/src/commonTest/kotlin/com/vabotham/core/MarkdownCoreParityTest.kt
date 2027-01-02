package com.vabotham.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkdownCoreParityTest {
    @Test
    fun normalizeHttpUrlTrimsPreservesCaseAndValidatesGrammar() {
        assertEquals("https://example.com/path", MarkdownEdits.normalizeHttpUrl("example.com/path"))
        assertEquals("http://example.com", MarkdownEdits.normalizeHttpUrl(" http://example.com "))
        assertEquals("HTTPS://Example.com", MarkdownEdits.normalizeHttpUrl("HTTPS://Example.com"))
        assertEquals("https://localhost:3001", MarkdownEdits.normalizeHttpUrl("localhost:3001"))
        assertEquals("https://example.com:8443/x", MarkdownEdits.normalizeHttpUrl("example.com:8443/x"))
        assertEquals("https://192.168.1.2:8080", MarkdownEdits.normalizeHttpUrl("192.168.1.2:8080"))
        assertEquals("https://[::1]:3001/path", MarkdownEdits.normalizeHttpUrl("[::1]:3001/path"))
        assertEquals("https://[2001:db8::1]/x", MarkdownEdits.normalizeHttpUrl("https://[2001:db8::1]/x"))
        assertEquals("https://[::ffff:192.0.2.128]", MarkdownEdits.normalizeHttpUrl("https://[::ffff:192.0.2.128]"))
        assertEquals("https://例え.テスト", MarkdownEdits.normalizeHttpUrl("例え.テスト"))
        assertEquals("http://myserver", MarkdownEdits.normalizeHttpUrl("http://myserver"))
        assertEquals("https://example.com/path?query=1#frag", MarkdownEdits.normalizeHttpUrl("example.com/path?query=1#frag"))
        assertEquals("https://example.com/a(b)", MarkdownEdits.normalizeHttpUrl("https://example.com/a(b)"))

        assertNull(MarkdownEdits.normalizeHttpUrl(""))
        assertNull(MarkdownEdits.normalizeHttpUrl("   "))
        assertNull(MarkdownEdits.normalizeHttpUrl("javascript:alert(1)"))
        assertNull(MarkdownEdits.normalizeHttpUrl("data:text/plain,hello"))
        assertNull(MarkdownEdits.normalizeHttpUrl("vbscript:msgbox(1)"))
        assertNull(MarkdownEdits.normalizeHttpUrl("file:///tmp/x"))
        assertNull(MarkdownEdits.normalizeHttpUrl("mailto:user@example.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("ftp://example.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("http:example.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https:///path"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://user:pass@"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://user:pass@example.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://example.com:0"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://example.com:65536"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://example.com:"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://foo_bar.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://-bad.example.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://bad..example.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://999.999.999.999"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://[::::]"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://[1:2:3:4:5:6:7:8:9]"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://[1:2:3:4:5:6:7::8::9]"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://example.com/a b"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://example.com/\u0007"))
        assertNull(MarkdownEdits.normalizeHttpUrl("https://example.com\\evil.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("foo/bar"))
        assertNull(MarkdownEdits.normalizeHttpUrl("myserver"))
        assertNull(MarkdownEdits.normalizeHttpUrl("/path"))
        assertNull(MarkdownEdits.normalizeHttpUrl("//example.com"))
        assertNull(MarkdownEdits.normalizeHttpUrl("?q"))
        assertNull(MarkdownEdits.normalizeHttpUrl("#frag"))
        assertNull(MarkdownEdits.normalizeHttpUrl("\\example.com"))
    }

    @Test
    fun normalizeMarkdownLinkDestinationRequiresBalancedParentheses() {
        assertEquals("https://en.wikipedia.org/wiki/Foo_(bar)", MarkdownEdits.normalizeMarkdownLinkDestination("https://en.wikipedia.org/wiki/Foo_(bar)"))
        assertNull(MarkdownEdits.normalizeMarkdownLinkDestination("https://example.com/a(b"))
        assertNull(MarkdownEdits.normalizeMarkdownLinkDestination("https://example.com/a)b("))
        assertNull(MarkdownEdits.normalizeMarkdownLinkDestination("https://example.com/a b"))
    }

    @Test
    fun referenceLabelNormalizationMatchesCommonMark() {
        assertEquals("foo bar", MarkdownEdits.normalizeReferenceLabel("  Foo \n\t Bar  "))
        assertEquals("[foo]", MarkdownEdits.normalizeReferenceLabel("[foo]"))
        assertEquals("[[foo]]", MarkdownEdits.normalizeReferenceLabel("[[foo]]"))
        assertEquals("a]b", MarkdownEdits.normalizeReferenceLabel("a\\]b"))
        assertEquals("a\\b", MarkdownEdits.normalizeReferenceLabel("a\\b"))
        assertEquals("a*b", MarkdownEdits.normalizeReferenceLabel("a\\*b"))
        assertEquals("a\\*b", MarkdownEdits.normalizeReferenceLabelContent("a\\*b"))
        assertEquals("x", MarkdownEdits.normalizeReferenceLabel("X"))
    }

    @Test
    fun lineToolbarHelpersStillWork() {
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
    fun markerRunAwareToggles() {
        val boldWord = "**word**"
        val italicOnBold = MarkdownEdits.toggleItalic(boldWord, 2, 6, "italic")!!
        assertEquals("***word***", italicOnBold.text)
        assertEquals(3, italicOnBold.selectionStart)
        assertEquals(7, italicOnBold.selectionEnd)

        val boldInsideTriple = MarkdownEdits.toggleBold("***word***", 3, 7, "bold")!!
        assertEquals("*word*", boldInsideTriple.text)
        assertEquals(1, boldInsideTriple.selectionStart)
        assertEquals(5, boldInsideTriple.selectionEnd)

        val italicInsideTriple = MarkdownEdits.toggleItalic("***word***", 3, 7, "italic")!!
        assertEquals("**word**", italicInsideTriple.text)
        assertEquals(2, italicInsideTriple.selectionStart)
        assertEquals(6, italicInsideTriple.selectionEnd)

        val fullBold = MarkdownEdits.toggleBold("**word**", 0, 8, "bold")!!
        assertEquals("word", fullBold.text)
        assertEquals(0, fullBold.selectionStart)
        assertEquals(4, fullBold.selectionEnd)

        val fullTripleBold = MarkdownEdits.toggleBold("***word***", 0, 10, "bold")!!
        assertEquals("*word*", fullTripleBold.text)

        val fullTripleItalic = MarkdownEdits.toggleItalic("***word***", 0, 10, "italic")!!
        assertEquals("**word**", fullTripleItalic.text)

        val underscoreInner = MarkdownEdits.toggleItalic("__word__", 2, 6, "italic")!!
        assertEquals("__*word*__", underscoreInner.text)

        val underscoreBold = MarkdownEdits.toggleBold("_word_", 1, 5, "bold")!!
        assertEquals("_**word**_", underscoreBold.text)

        assertEquals("word", MarkdownEdits.toggleBold("__word__", 2, 6, "bold")!!.text)
        assertEquals("word", MarkdownEdits.toggleItalic("_word_", 1, 5, "italic")!!.text)
        assertEquals("~~word~~", MarkdownEdits.toggleStrikethrough("word", 0, 4, "strike")!!.text)
        assertEquals("word", MarkdownEdits.toggleStrikethrough("~~word~~", 2, 6, "strike")!!.text)
        assertEquals("`word`", MarkdownEdits.toggleInlineCode("word", 0, 4, "code")!!.text)
        assertEquals("word", MarkdownEdits.toggleInlineCode("`word`", 1, 5, "code")!!.text)
    }

    @Test
    fun markerRunEdgeCasesAndLinksNoOp() {
        // Plain text between two separate formatted spans must still wrap.
        assertEquals("*a* *b* *c*", MarkdownEdits.toggleItalic("*a* b *c*", 4, 5, "italic")!!.text)
        assertEquals("**a** **b** **c**", MarkdownEdits.toggleBold("**a** b **c**", 6, 7, "bold")!!.text)
        // Strict subset inside an existing style span.
        assertNull(MarkdownEdits.toggleBold("**word**", 3, 5, "bold"))
        // Asymmetric selection includes one side's markers / partial content.
        assertNull(MarkdownEdits.toggleBold("**word**", 0, 4, "bold"))
        assertNull(MarkdownEdits.toggleBold("word**", 0, 6, "bold"))
        // Selection cuts through a marker run.
        assertNull(MarkdownEdits.toggleBold("**word**", 0, 1, "bold"))
        assertNull(MarkdownEdits.toggleBold("**word**", 1, 7, "bold"))
        // Multi-backtick and longer tilde runs are read-only no-ops.
        assertNull(MarkdownEdits.toggleInlineCode("``code``", 2, 6, "code"))
        assertNull(MarkdownEdits.toggleStrikethrough("~~~word~~~", 3, 7, "strike"))
        // Formatting buttons no-op inside link/image spans; empty cursor outside inserts placeholder.
        assertNull(MarkdownEdits.toggleBold("[label](https://example.com)", 2, 2, "bold"))
        assertNull(MarkdownEdits.toggleItalic("![alt](https://example.com/x.png)", 2, 5, "italic"))
        val empty = MarkdownEdits.toggleBold("abc", 1, 1, "bold")!!
        assertEquals("a**bold**bc", empty.text)
        assertEquals(3, empty.selectionStart)
        assertEquals(7, empty.selectionEnd)
    }

    @Test
    fun linkTargetScansInlineReferenceImageAndEditsDestination() {
        val inline = "see [docs](https://example.com/a_(b) \"Title\") now"
        val linkSpan = MarkdownEdits.linkTarget(inline, 6, 6)
        val existing = assertIs<MarkdownLinkTarget.ExistingInlineLink>(linkSpan)
        assertEquals("https://example.com/a_(b)", MarkdownEdits.linkDestinationText(inline, existing))
        assertEquals("\"Title\"", inline.substring(existing.titleStart!! - 1, existing.titleEnd!! + 1))
        val edited = MarkdownEdits.editLinkDestination(inline, existing, "https://new.example/x")!!
        assertEquals("see [docs](https://new.example/x \"Title\") now", edited.text)
        assertNull(MarkdownEdits.editLinkDestination(inline, existing, "https://example.com/a(b"))

        val angle = "x [a](<https://example.com/a(b)>) y"
        val angleLink = assertIs<MarkdownLinkTarget.ExistingInlineLink>(MarkdownEdits.linkTarget(angle, 3, 3))
        assertTrue(angleLink.destinationInAngleBrackets)
        assertEquals("<https://example.com/a(b)>", angle.substring(angleLink.destinationStart - 1, angleLink.destinationEnd + 1))

        val partial = assertIs<MarkdownLinkTarget.ExistingInlineLink>(MarkdownEdits.linkTarget(inline, 7, 9))
        assertEquals("https://example.com/a_(b)", MarkdownEdits.linkDestinationText(inline, partial))

        assertIs<MarkdownLinkTarget.NewLink>(MarkdownEdits.linkTarget("plain text", 0, 5))
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget("see [docs](https://example.com) trailing", 3, 20))
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget("[a](https://a.example) [b](https://b.example)", 0, 24))

        // Reference-style links are protected only when matching definitions exist.
        val ref = "[foo][id]\n\n[id]: https://example.com"
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget(ref, 2, 2))
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget(ref, 0, 10))
        assertIs<MarkdownLinkTarget.NewLink>(MarkdownEdits.linkTarget("[foo][id]", 2, 2))
        val collapsedRef = "[foo][]\n\n[foo]: https://example.com"
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget(collapsedRef, 2, 2))
        assertIs<MarkdownLinkTarget.NewLink>(MarkdownEdits.linkTarget("[foo][]", 2, 2))
        val shortcut = "[Foo  Bar]\n\n[foo bar]: https://example.com"
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget(shortcut, 2, 4))
        assertIs<MarkdownLinkTarget.NewLink>(MarkdownEdits.linkTarget("[Foo  Bar]", 2, 4))
        // Definitions inside fenced code blocks are not real definitions.
        val fencedDef = "```\n[foo]: https://example.com\n```\n[foo]"
        assertIs<MarkdownLinkTarget.NewLink>(MarkdownEdits.linkTarget(fencedDef, fencedDef.length - 2, fencedDef.length - 2))
        // Four-space indented fences are indented code, not fences.
        val indentedFence = "    ```\n[id]: https://example.com\n\n[id]"
        assertIs<MarkdownLinkTarget.Blocked>(
            MarkdownEdits.linkTarget(indentedFence, indentedFence.length - 2, indentedFence.length - 2),
        )
        // Four-space indented quote marker is not a blockquote definition.
        val indentedQuote = "    > [id]: https://example.com\n\n[id]"
        assertIs<MarkdownLinkTarget.NewLink>(
            MarkdownEdits.linkTarget(indentedQuote, indentedQuote.length - 2, indentedQuote.length - 2),
        )
        // Quote markers inside an open fence do not close/open fences early.
        val fenceWithQuote = "```\n> ```\n[id]: https://example.com\n```\n\n[foo]"
        assertIs<MarkdownLinkTarget.NewLink>(
            MarkdownEdits.linkTarget(fenceWithQuote, fenceWithQuote.length - 2, fenceWithQuote.length - 2),
        )
        // A label line with no destination is not a definition.
        val emptyDestination = "[id]:\n\n[id]"
        assertIs<MarkdownLinkTarget.NewLink>(
            MarkdownEdits.linkTarget(emptyDestination, emptyDestination.length - 2, emptyDestination.length - 2),
        )
        // Valid blockquote definitions are still detected.
        val blockQuoteDef = "> [id]: https://example.com\n\n[id]"
        assertIs<MarkdownLinkTarget.Blocked>(
            MarkdownEdits.linkTarget(blockQuoteDef, blockQuoteDef.length - 2, blockQuoteDef.length - 2),
        )
        // Escaped bracket labels use the same normalization as the preview parser.
        val escapedLabel = "[a\\]b]\n\n[a\\]b]: https://example.com"
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget(escapedLabel, 2, 2))
        val escapedFullReference = "[x][a\\]b]\n\n[a\\]b]: https://example.com"
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget(escapedFullReference, 1, 1))
        assertIs<MarkdownLinkTarget.NewLink>(MarkdownEdits.linkTarget("[x][a\\]b]", 1, 1))
        // Code span scanning ignores backslashes for closing-backtick matching.
        val codeWithSlash = "`a\\` [x](https://example.com)"
        assertIs<MarkdownLinkTarget.ExistingInlineLink>(MarkdownEdits.linkTarget(codeWithSlash, 6, 6))

        // Image syntax is excluded/no-op for link editing.
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget("![alt](https://example.com/x.png)", 2, 2))
        assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget("![alt](https://example.com/x.png)", 0, 6))
    }

    @Test
    fun referenceImageSyntaxIsProtectedWithAndWithoutDefinitions() {
        val sources = listOf(
            "![alt][id]",
            "![alt][id]\n\n[id]: https://example.com/x.png",
            "![alt][]",
            "![alt][]\n\n[alt]: https://example.com/x.png",
            "![alt]",
            "![alt]\n\n[alt]: https://example.com/x.png",
            "![][id]",
        )
        for (source in sources) {
            assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget(source, 2, 5), source)
            assertIs<MarkdownLinkTarget.Blocked>(MarkdownEdits.linkTarget(source, 2, 2), source)
            assertNull(MarkdownEdits.toggleBold(source, 2, 5, "bold"), source)
            assertNull(MarkdownEdits.toggleItalic(source, 2, 5, "italic"), source)
            assertNull(MarkdownEdits.toggleStrikethrough(source, 2, 5, "strike"), source)
            assertNull(MarkdownEdits.toggleInlineCode(source, 2, 5, "code"), source)
        }
    }

    @Test
    fun linkEditPreservesLabelAndTitleAndRejectsUnbalancedDestination() {
        val text = "[**bold** and `code`](https://example.com \"Title\")"
        val link = assertIs<MarkdownLinkTarget.ExistingInlineLink>(MarkdownEdits.linkTarget(text, 3, 3))
        val edited = MarkdownEdits.editLinkDestination(text, link, "https://new.example/x")!!
        assertEquals("[**bold** and `code`](https://new.example/x \"Title\")", edited.text)
        assertEquals(0, edited.selectionStart)
        assertEquals(edited.text.length, edited.selectionEnd)
    }

    @Test
    fun listContinuationHandlesUnorderedOrderedSplitExitAndFences() {
        fun enter(old: String, cursor: Int): MarkdownEditResult? =
            MarkdownEdits.continueListOnNewline(old, cursor, cursor, old.substring(0, cursor) + "\n" + old.substring(cursor), cursor + 1, cursor + 1)

        assertEquals("- item\n- ", enter("- item", 6)!!.text)
        assertEquals("- item\n- ".length, enter("- item", 6)!!.selectionStart)
        assertEquals("* item\n* ", enter("* item", 6)!!.text)
        assertEquals("+ item\n+ ", enter("+ item", 6)!!.text)
        assertEquals("1. first\n2. ", enter("1. first", 8)!!.text)
        assertEquals("9. ninth\n10. ", enter("9. ninth", 8)!!.text)
        assertEquals("- A\n- B", enter("- AB", 3)!!.text)
        // Mid-line split: trailing content follows the new marker, cursor after marker.
        val split = enter("1. AB", 4)!!
        assertEquals("1. A\n2. B", split.text)
        assertEquals(8, split.selectionStart)
        // Empty item exits list by removing marker.
        val exited = enter("- a\n- ", 6)!!
        assertEquals("- a\n", exited.text)
        assertEquals(4, exited.selectionStart)
        assertEquals(4, exited.selectionEnd)
        // Non-collapsed / paste / wrong selection / indentation / fenced code are pass-through.
        assertNull(MarkdownEdits.continueListOnNewline("- item", 0, 6, "- item\n", 7, 7))
        assertNull(MarkdownEdits.continueListOnNewline("- item", 6, 6, "- item\nnext", 7, 11))
        assertNull(MarkdownEdits.continueListOnNewline("  - item", 8, 8, "  - item\n", 9, 9))
        val fenced = "```\n- item"
        assertNull(enter(fenced, fenced.length))
        val closedFence = "```\ncode\n```\n- item"
        assertNotNull(enter(closedFence, closedFence.length))
        val tildeOpen = "~~~\n- item"
        assertNull(enter(tildeOpen, tildeOpen.length))
        assertNull(enter("999999999999999999999. item", 26))
        val longOverflow = "9223372036854775807. item"
        assertNull(enter(longOverflow, longOverflow.length))
        val intOverflow = "2147483647. item"
        assertNull(enter(intOverflow, intOverflow.length))
        assertFalse(MarkdownEdits.isInsideFencedCodeBlock("```\ncode\n```", 12))
        assertTrue(MarkdownEdits.isInsideFencedCodeBlock("~~~\ncode", 9))
    }
}
