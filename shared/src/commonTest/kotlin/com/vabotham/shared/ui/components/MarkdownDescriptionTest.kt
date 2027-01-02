package com.vabotham.shared.ui.components

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.mikepenz.markdown.model.parseMarkdown
import com.vabotham.core.MarkdownEdits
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
    fun selectionTrackerPreservesSelectionAcrossToolbarFocusLoss() {
        val tracker = MarkdownSelectionTracker()
        val selected = TextFieldValue("selected txt", TextRange(9, 12))
        tracker.onValueChange(selected)
        tracker.captureToolbarPress(selected)

        val collapsed = TextFieldValue(selected.text, TextRange(12))
        tracker.onValueChange(collapsed)
        val resolved = tracker.resolve(collapsed)
        assertEquals(TextRange(9, 12), resolved)

        val bold = MarkdownEdits.toggleBold(collapsed.text, resolved.start, resolved.end, "bold text")!!
        assertEquals("selected **txt**", bold.text)
        assertEquals(11, bold.selectionStart)
        assertEquals(14, bold.selectionEnd)
    }

    @Test
    fun selectionTrackerSupportsKeyboardToolbarActivationAfterFocusLoss() {
        val tracker = MarkdownSelectionTracker()
        val selected = TextFieldValue("word", TextRange(0, 4))
        tracker.onValueChange(selected)

        // Tabbing to the toolbar collapses the field selection without a toolbar pointer press.
        val collapsed = TextFieldValue("word", TextRange(4))
        tracker.onValueChange(collapsed)
        assertEquals(TextRange(0, 4), tracker.resolve(collapsed))
    }

    @Test
    fun selectionTrackerClearsStaleRangesOnEditorInteraction() {
        val current = TextFieldValue("hello world", TextRange(0, 5))
        val tracker = MarkdownSelectionTracker()
        tracker.onValueChange(current)

        tracker.onEditorPress()
        val collapsed = TextFieldValue(current.text, TextRange(5))
        assertEquals(TextRange(5), tracker.resolve(collapsed))

        tracker.onValueChange(current)
        val edited = TextFieldValue("${current.text}!", TextRange(12))
        tracker.onValueChange(edited)
        assertEquals(TextRange(12), tracker.resolve(edited))

        tracker.onValueChange(current)
        tracker.onApplied(TextFieldValue(current.text, TextRange(5)))
        assertEquals(TextRange(5), tracker.resolve(TextFieldValue(current.text, TextRange(5))))
    }

    @Test
    fun selectionTrackerPointerCaptureUsesIntentionalCursorMove() {
        val tracker = MarkdownSelectionTracker()
        tracker.onValueChange(TextFieldValue("hello world", TextRange(0, 5)))

        // The user intentionally moved the cursor to the end, clearing the old remembered range.
        tracker.onEditorPress()
        val atEnd = TextFieldValue("hello world", TextRange(11))
        tracker.onValueChange(atEnd)
        tracker.captureToolbarPress(atEnd)
        val collapsed = TextFieldValue(atEnd.text, TextRange(11))
        tracker.onValueChange(collapsed)
        assertEquals(TextRange(11), tracker.resolve(collapsed))
    }

    @Test
    fun selectionTrackerPointerCaptureKeepsRememberedSelectionAfterFocusLoss() {
        val tracker = MarkdownSelectionTracker()
        val selected = TextFieldValue("hello world", TextRange(0, 5))
        tracker.onValueChange(selected)

        // Keyboard focus already moved to the toolbar, so the field selection is collapsed.
        val collapsed = TextFieldValue(selected.text, TextRange(5))
        tracker.onValueChange(collapsed)
        tracker.captureToolbarPress(collapsed)
        assertEquals(TextRange(0, 5), tracker.resolve(collapsed))
    }

    @Test
    fun selectionTrackerKeepsRememberedSelectionAfterNoOpToolbarAction() {
        val tracker = MarkdownSelectionTracker()
        val selected = TextFieldValue("**word**", TextRange(2, 6))
        tracker.onValueChange(selected)
        tracker.captureToolbarPress(selected)
        val collapsed = TextFieldValue(selected.text, TextRange(6))
        tracker.onValueChange(collapsed)

        // A no-op toolbar action clears only the pointer snapshot, preserving the selection.
        tracker.clearToolbarPress()
        assertEquals(TextRange(2, 6), tracker.resolve(collapsed))
    }

    @Test
    fun selectionTrackerNormalizesReversedSelectionsAndUpdatesAfterApply() {
        val tracker = MarkdownSelectionTracker()
        val reversed = TextFieldValue("abcdef", TextRange(4, 1))
        tracker.onValueChange(reversed)
        assertEquals(TextRange(1, 4), tracker.resolve(TextFieldValue("abcdef", TextRange(4))))

        tracker.onApplied(TextFieldValue("ab**cde**f", TextRange(2, 7)))
        assertEquals(TextRange(2, 7), tracker.resolve(TextFieldValue("ab**cde**f", TextRange(7))))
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
