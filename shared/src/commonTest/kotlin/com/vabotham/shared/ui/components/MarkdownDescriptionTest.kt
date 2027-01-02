package com.vabotham.shared.ui.components

import com.mikepenz.markdown.model.parseMarkdown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarkdownDescriptionTest {
    @Test
    fun initialModeDefaultsToWriteWhenEmptyAndEditable() {
        assertFalse(initialMarkdownPreviewMode(description = "", readOnly = false))
        assertFalse(initialMarkdownPreviewMode(description = "   \n\t ", readOnly = false))
    }

    @Test
    fun initialModeDefaultsToPreviewWhenNonBlankOrReadOnly() {
        assertTrue(initialMarkdownPreviewMode(description = "Notes", readOnly = false))
        assertTrue(initialMarkdownPreviewMode(description = "", readOnly = true))
        assertTrue(initialMarkdownPreviewMode(description = "Notes", readOnly = true))
    }

    @Test
    fun normalizingReferenceHandlerMatchesCommonMarkLabels() {
        val handler = NormalizingReferenceLinkHandler()
        handler.store("  Foo \n Bar  ", "https://example.com")
        assertEquals("https://example.com", handler.find("foo bar"))
        assertEquals("https://example.com", handler.find(" FOO\tBAR "))
        assertEquals("", handler.find("missing"))
        handler.store("[Baz  Qux]", "https://baz.example")
        assertEquals("https://baz.example", handler.find("baz qux"))
        assertEquals("https://baz.example", handler.find("[BAZ\tQUX]"))
        handler.store("[a\\b]", "https://slash.example")
        assertEquals("https://slash.example", handler.find("a\\b"))
    }

    @Test
    fun freshParseDoesNotLeakStaleReferenceDefinitions() {
        val old = parseMarkdown(
            content = "[x][id]\n\n[id]: https://old.example\n",
            referenceLinkHandler = NormalizingReferenceLinkHandler(),
        )
        assertEquals("https://old.example", old.referenceLinkHandler.find(" ID "))
        val removed = parseMarkdown(
            content = "[x][id]\n",
            referenceLinkHandler = NormalizingReferenceLinkHandler(),
        )
        assertEquals("", removed.referenceLinkHandler.find("id"))
        val changed = parseMarkdown(
            content = "[x][id]\n\n[id]: https://new.example\n",
            referenceLinkHandler = NormalizingReferenceLinkHandler(),
        )
        assertEquals("https://new.example", changed.referenceLinkHandler.find("id"))
    }

    @Test
    fun safeUriHandlerOnlyOpensNormalizedHttpLinks() {
        val opened = mutableListOf<String>()
        val handler = SafeMarkdownUriHandler { opened += it }
        handler.openUri("https://example.com/path")
        handler.openUri(" http://example.com ")
        handler.openUri("example.com/path")
        handler.openUri("javascript:alert(1)")
        handler.openUri("mailto:user@example.com")
        handler.openUri("file:///tmp/x")
        assertEquals(
            listOf("https://example.com/path", "http://example.com", "https://example.com/path"),
            opened,
        )
    }
}
