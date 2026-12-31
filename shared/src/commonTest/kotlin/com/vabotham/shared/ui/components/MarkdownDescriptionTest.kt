package com.vabotham.shared.ui.components

import kotlin.test.Test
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
}
