package com.vabotham.shared.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import com.mikepenz.markdown.annotator.DefaultAnnotatorSettings
import com.mikepenz.markdown.annotator.buildMarkdownAnnotatedString
import com.mikepenz.markdown.model.ReferenceLinkHandler
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.parseMarkdown
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private fun buildPreviewAnnotatedStringForTest(
    content: String,
    node: ASTNode,
    referenceLinkHandler: ReferenceLinkHandler = NormalizingReferenceLinkHandler(),
    linkStyle: SpanStyle = SpanStyle(),
    onOpenLink: (String) -> Unit = {},
): AnnotatedString {
    val holder = AnnotatorSettingsHolder()
    val annotator = markdownAnnotator { childContent, child ->
        val settings = holder.settings ?: return@markdownAnnotator false
        appendAnnotatedNode(childContent, child, settings, linkStyle, onOpenLink)
    }
    val settings = DefaultAnnotatorSettings(
        linkTextSpanStyle = TextLinkStyles(style = linkStyle),
        codeSpanStyle = SpanStyle(fontFamily = FontFamily.Monospace),
        annotator = annotator,
        referenceLinkHandler = referenceLinkHandler,
        highlightSpanStyle = SpanStyle(),
    )
    holder.settings = settings
    return buildAnnotatedString {
        buildMarkdownAnnotatedString(content, node.children, settings)
    }
}

class MarkdownPreviewPolicyTest {
    private val linkStyle = SpanStyle(color = Color.Blue)

    private fun parseSuccess(content: String): Pair<String, State.Success> {
        val state = parseMarkdown(
            content = content,
            referenceLinkHandler = NormalizingReferenceLinkHandler(),
        )
        return content to assertIs<State.Success>(state)
    }

    private fun findFirst(node: ASTNode, type: IElementType): ASTNode? {
        if (node.type == type) return node
        for (child in node.children) {
            findFirst(child, type)?.let { return it }
        }
        return null
    }

    private fun renderFirstParagraph(content: String): AnnotatedString {
        val (source, state) = parseSuccess(content)
        val paragraph = assertNotNull(findFirst(state.node, MarkdownElementTypes.PARAGRAPH))
        return buildPreviewAnnotatedStringForTest(
            content = source,
            node = paragraph,
            referenceLinkHandler = state.referenceLinkHandler,
            linkStyle = linkStyle,
            onOpenLink = {},
        )
    }

    private fun linkTags(annotated: AnnotatedString): List<String> =
        annotated.getLinkAnnotations(0, annotated.length)
            .mapNotNull { (it.item as? LinkAnnotation.Clickable)?.tag }

    @Test
    fun angleBracketAndReferenceDestinationsResolve() {
        val direct = renderFirstParagraph("[a](<https://example.com>)")
        assertEquals("a", direct.text)
        assertEquals(listOf("https://example.com"), linkTags(direct))

        val withTitle = renderFirstParagraph("[a](<https://example.com/a(b)> \"t\")")
        assertEquals(listOf("https://example.com/a(b)"), linkTags(withTitle))

        val reference = renderFirstParagraph("[x][id]\n\n[id]: <https://example.com>\n")
        assertEquals("x", reference.text)
        assertEquals(listOf("https://example.com"), linkTags(reference))

        val collapsedReference = renderFirstParagraph("[x][]\n\n[x]: https://example.com\n")
        assertEquals(listOf("https://example.com"), linkTags(collapsedReference))

        val shortcutReference = renderFirstParagraph("[Example]\n\n[example]: https://example.com\n")
        assertEquals(listOf("https://example.com"), linkTags(shortcutReference))
    }

    @Test
    fun linkLabelsRenderInlineFormattingAndUnsafeLinksStayPlain() {
        val formatted = renderFirstParagraph("[**bold** and `code`](https://example.com)")
        assertTrue(linkTags(formatted).contains("https://example.com"))
        assertTrue(formatted.text.contains("bold"))
        assertTrue(formatted.text.contains("code"))
        val spanCount = formatted.spanStyles.size
        assertTrue(spanCount > 0)

        val unsafe = renderFirstParagraph("[click](javascript:alert(1)) user@example.com <script>")
        assertTrue(linkTags(unsafe).isEmpty())
        assertTrue(unsafe.text.contains("click"))
        assertTrue(unsafe.text.contains("user@example.com"))
        assertTrue(unsafe.text.contains("<script>"))
    }

    @Test
    fun rawHtmlIsLiteralAndImagesUseCompactInertAlt() {
        val html = renderFirstParagraph("<b>not html</b>")
        assertEquals("<b>not html</b>", html.text)

        val image = renderFirstParagraph("before ![alt](https://example.com/x.png) after")
        assertEquals("before alt after", image.text)
        assertFalse(image.text.contains("https://"))
        assertTrue(
            image.getStringAnnotations(0, image.length)
                .none { it.item.startsWith("MARKDOWN_TAG_IMAGE_URL_") },
        )

        val emptyAltImage = renderFirstParagraph("before ![](https://example.com/x.png) after")
        assertFalse(emptyAltImage.text.contains("https://"))
        assertTrue(
            emptyAltImage.getStringAnnotations(0, emptyAltImage.length)
                .none { it.item.startsWith("MARKDOWN_TAG_IMAGE_URL_") },
        )
    }

    @Test
    fun customDispositionSuppressesInternalSyntaxAndListFiltersWhitespace() {
        val (_, definitionState) = parseSuccess("[x][id]\n\n[id]: https://example.com\n")
        val definition = assertNotNull(findFirst(definitionState.node, MarkdownElementTypes.LINK_DEFINITION))
        assertEquals(
            PreviewCustomDisposition.Suppress,
            previewCustomDisposition(MarkdownElementTypes.LINK_DEFINITION, definition),
        )
        assertFalse(previewIsRootNodeVisible(definition))
        assertTrue(previewIsRootNodeVisible(assertNotNull(findFirst(definitionState.node, MarkdownElementTypes.PARAGRAPH))))

        val (_, quoteState) = parseSuccess("> quoted")
        val quoteToken = assertNotNull(findFirst(quoteState.node, MarkdownTokenTypes.BLOCK_QUOTE))
        assertEquals(
            PreviewCustomDisposition.Suppress,
            previewCustomDisposition(MarkdownTokenTypes.BLOCK_QUOTE, quoteToken),
        )

        val (_, listState) = parseSuccess("- a\n  - nested")
        val listItem = assertNotNull(findFirst(listState.node, MarkdownElementTypes.LIST_ITEM))
        val visibleChildren = previewListContentChildren(listItem)
        assertTrue(
            visibleChildren.none {
                it.type == MarkdownTokenTypes.WHITE_SPACE ||
                    it.type == MarkdownTokenTypes.EOL ||
                    it.type == MarkdownTokenTypes.BLOCK_QUOTE ||
                    it.type == MarkdownTokenTypes.LIST_BULLET ||
                    it.type == MarkdownTokenTypes.LIST_NUMBER ||
                    it.type == GFMTokenTypes.CHECK_BOX
            },
        )
        assertTrue(
            visibleChildren.any {
                it.type == MarkdownElementTypes.UNORDERED_LIST ||
                    it.type == MarkdownElementTypes.PARAGRAPH
            },
        )
    }

    @Test
    fun taskListMarkersPreserveOrderedNumbersAndUncheckedLiteralText() {
        val (content, taskState) = parseSuccess("1. [x] done\n2. [ ] open\n")
        val firstCheckbox = assertNotNull(findFirst(taskState.node, GFMTokenTypes.CHECK_BOX))
        assertEquals("[x]", previewCheckboxText(content, firstCheckbox))
        assertEquals("1. ", previewListOrderedPrefix(ordered = true, index = 0, initialNumber = 1))
        assertEquals("3. ", previewListOrderedPrefix(ordered = true, index = 2, initialNumber = 1))
        assertEquals(null, previewListOrderedPrefix(ordered = false, index = 0, initialNumber = 1))
    }
}
