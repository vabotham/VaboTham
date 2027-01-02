package com.vabotham.shared.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.mikepenz.markdown.annotator.DefaultAnnotatorSettings
import com.mikepenz.markdown.annotator.buildMarkdownAnnotatedString
import com.mikepenz.markdown.model.DefaultMarkdownTypography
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

    private fun findAll(node: ASTNode, type: IElementType, out: MutableList<ASTNode> = mutableListOf()): List<ASTNode> {
        if (node.type == type) out += node
        for (child in node.children) findAll(child, type, out)
        return out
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
        val checkboxes = findAll(taskState.node, GFMTokenTypes.CHECK_BOX)
        assertEquals(listOf("[x]", "[ ]"), checkboxes.map { previewCheckboxText(content, it) })
        assertEquals("1. ", previewListOrderedPrefix(ordered = true, index = 0, initialNumber = 1))
        assertEquals("3. ", previewListOrderedPrefix(ordered = true, index = 2, initialNumber = 1))
        assertEquals(null, previewListOrderedPrefix(ordered = false, index = 0, initialNumber = 1))

        val (orderedContent, orderedState) = parseSuccess("3. [x] three\n4. [ ] four\n")
        val orderedList = assertNotNull(findFirst(orderedState.node, MarkdownElementTypes.ORDERED_LIST))
        val items = orderedList.children.filter { it.type == MarkdownElementTypes.LIST_ITEM }
        val initial = previewListInitialNumber(items, orderedContent)
        assertEquals(3, initial)
        assertEquals("3. ", previewListOrderedPrefix(ordered = true, index = 0, initialNumber = initial))
        assertEquals("4. ", previewListOrderedPrefix(ordered = true, index = 1, initialNumber = initial))
    }

    @Test
    fun fencedCodeExtractionPreservesIndentationAndHandlesContainerAndLineEndingCases() {
        fun extract(source: String): String {
            val normalized = normalizeMarkdownLineEndings(source)
            val (content, state) = parseSuccess(normalized)
            val node = assertNotNull(findFirst(state.node, MarkdownElementTypes.CODE_FENCE))
            return codeFenceText(content, node)
        }

        assertEquals("  indented\n    more", extract("```\n  indented\n    more\n```"))
        assertEquals("  indented\n    more", extract("```\n  indented\n    more"))
        assertEquals("  indented\n    more", extract("```\n  indented\n    more\n"))
        assertEquals("", extract("```\n```"))
        assertEquals("", extract("```\n\n```"))
        assertEquals("val x = 1", extract("```kotlin\nval x = 1\n```"))
        assertEquals("line1\nline2\n\nline4", extract("```\nline1\nline2\n\nline4\n```"))
        assertEquals("   ", extract("```\n   \n```"))
        assertEquals("  indented\n    more", extract("  ```\n    indented\n      more\n  ```"))
        assertEquals("> literal\ncode", extract("> ```\n> > literal\n> code\n> ```"))
        assertEquals("  indented\n    more", extract("~~~\n  indented\n    more\n~~~"))
        assertEquals("code\n  more", extract("- item\n\n  ```\n  code\n    more\n  ```"))
        assertEquals("code\n  more", extract("1. item\n\n   ```\n   code\n     more\n   ```"))
        assertEquals("code\n  more", extract("- outer\n  - inner\n\n    ```\n    code\n      more\n    ```"))
        assertEquals("code\n  more", extract("> - item\n>\n>   ```\n>   code\n>     more\n>   ```"))
        assertEquals("code\n\n  more", extract("- item\n\n  ```\n  code\n\n    more\n  ```"))
        assertEquals("code", extract("```\r\ncode\r\n```\r\n"))
        assertEquals("a\nb", extract("```\r\na\r\nb\r\n```"))
        assertEquals("a\nb", extract("```\r\na\r\nb"))
        assertEquals("", extract("```\r\n```"))
        assertEquals("code", extract("> ```\r\n> code\r\n> ```"))
        assertEquals("a\nb", extract("```\r\na\r\nb\r\n```\r\n"))
    }

    @Test
    fun indentedCodeExtractionRemovesOnlySyntaxIndent() {
        fun extract(source: String): String {
            val normalized = normalizeMarkdownLineEndings(source)
            val (content, state) = parseSuccess(normalized)
            val node = assertNotNull(findFirst(state.node, MarkdownElementTypes.CODE_BLOCK))
            return codeBlockText(content, node)
        }

        assertEquals("  all six\n    more eight", extract("      all six\n        more eight\n"))
        assertEquals("code\n\nmore", extract("    code\n\n    more\n"))
        assertEquals("code", extract("    code\n"))
        assertEquals("code\nmore", extract("- item\n\n      code\n      more"))
        assertEquals("code\n\nmore", extract("- item\n\n      code\n\n      more"))
        assertEquals("code\nmore", extract("1. item\n\n       code\n       more"))
        assertEquals("code\nmore", extract("> - item\n>\n>       code\n>       more"))
        assertEquals("a\nb", extract("    a\r\n    b\r\n"))
    }

    @Test
    fun customDispositionRecursesCompositesAndEmitsRawLeaves() {
        val (paragraphContent, paragraphState) = parseSuccess("plain text")
        val paragraph = assertNotNull(findFirst(paragraphState.node, MarkdownElementTypes.PARAGRAPH))
        assertEquals(
            PreviewCustomDisposition.Recurse,
            previewCustomDisposition(MarkdownElementTypes.PARAGRAPH, paragraph),
        )
        assertEquals(paragraph.children, previewCustomRecursionChildren(MarkdownElementTypes.PARAGRAPH, paragraph))
        assertEquals(null, previewCustomRawText(paragraphContent, MarkdownElementTypes.PARAGRAPH, paragraph))

        val textNode = assertNotNull(findFirst(paragraphState.node, MarkdownTokenTypes.TEXT))
        assertEquals(
            PreviewCustomDisposition.RawLeaf,
            previewCustomDisposition(MarkdownTokenTypes.TEXT, textNode),
        )
        assertEquals("plain text", previewCustomRawText(paragraphContent, MarkdownTokenTypes.TEXT, textNode))
        assertTrue(previewCustomRecursionChildren(MarkdownTokenTypes.TEXT, textNode).isEmpty())

        val htmlContent = "<div>raw</div>\n"
        val (_, htmlState) = parseSuccess(htmlContent)
        val htmlBlock = assertNotNull(findFirst(htmlState.node, MarkdownElementTypes.HTML_BLOCK))
        assertEquals(
            PreviewCustomDisposition.LiteralSource,
            previewCustomDisposition(MarkdownElementTypes.HTML_BLOCK, htmlBlock),
        )
        assertEquals(
            "<div>raw</div>",
            previewCustomRawText(htmlContent, MarkdownElementTypes.HTML_BLOCK, htmlBlock),
        )
    }

    @Test
    fun quoteTypographyAndLocalizedAccessibilityLabelsUseConfiguredValues() {
        val base = DefaultMarkdownTypography(
            h1 = TextStyle(color = Color.Black, fontWeight = FontWeight.Bold),
            h2 = TextStyle.Default,
            h3 = TextStyle.Default,
            h4 = TextStyle.Default,
            h5 = TextStyle.Default,
            h6 = TextStyle.Default,
            text = TextStyle.Default,
            code = TextStyle(color = Color.Green),
            inlineCode = TextStyle(color = Color.Cyan),
            quote = TextStyle.Default,
            paragraph = TextStyle.Default,
            ordered = TextStyle.Default,
            bullet = TextStyle.Default,
            list = TextStyle.Default,
            textLink = TextLinkStyles(style = SpanStyle(color = Color.Blue)),
            table = TextStyle(color = Color.Yellow),
            alertTitle = TextStyle(color = Color.Magenta),
        )
        val quote = previewQuoteTypography(base, Color.Red)
        listOf(
            quote.h1,
            quote.h2,
            quote.h3,
            quote.h4,
            quote.h5,
            quote.h6,
            quote.text,
            quote.quote,
            quote.paragraph,
            quote.ordered,
            quote.bullet,
            quote.list,
        ).forEach { style ->
            assertEquals(Color.Red, style.color)
            assertEquals(FontStyle.Italic, style.fontStyle)
        }
        assertEquals(base.code, quote.code)
        assertEquals(base.inlineCode, quote.inlineCode)
        assertEquals(base.textLink, quote.textLink)
        assertEquals(base.table, quote.table)
        assertEquals(base.alertTitle, quote.alertTitle)

        val bar = previewQuoteBarStyle(base.quote, Color.Blue)
        assertEquals(Color.Blue, bar.color)
        assertEquals(FontStyle.Italic, bar.fontStyle)

        val labels = previewMarkdownA11yLabels(
            blockquote = "Cita",
            codeBlock = "Bloque de código",
            copyCode = "Copiar código",
            alert = "Alerta",
        )
        assertEquals("Cita", labels.blockquote)
        assertEquals("Bloque de código", labels.codeBlock)
        assertEquals("Bloque de código", labels.codeBlockWithLanguage("kotlin"))
        assertEquals("Bloque de código", labels.codeLanguage("kotlin"))
        assertEquals("Bloque de código", labels.codeFallbackLanguage)
        assertEquals("Copiar código", labels.copyCode)
        assertEquals("Alerta", labels.alert("warning"))
        assertFalse(labels.codeBlock.contains("Code block"))
    }
}
