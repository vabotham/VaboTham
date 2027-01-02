package com.vabotham.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.annotator.AnnotatorSettings
import com.mikepenz.markdown.annotator.DefaultAnnotatorSettings
import com.mikepenz.markdown.annotator.buildMarkdownAnnotatedString
import com.mikepenz.markdown.compose.LocalMarkdownA11yLabels
import com.mikepenz.markdown.compose.LocalMarkdownComponents
import com.mikepenz.markdown.compose.LocalMarkdownPadding
import com.mikepenz.markdown.compose.LocalMarkdownTypography
import com.mikepenz.markdown.compose.MarkdownElement
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownBlockQuote
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.DefaultMarkdownTypography
import com.mikepenz.markdown.model.MarkdownA11yLabels
import com.mikepenz.markdown.model.MarkdownTypography
import com.mikepenz.markdown.model.NoOpImageTransformerImpl
import com.mikepenz.markdown.model.ReferenceLinkHandler
import com.mikepenz.markdown.model.ReferenceLinkHandlerImpl
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.markdownAnimations
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownDimens
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.parseMarkdown
import com.mikepenz.markdown.utils.getUnescapedTextInNode
import com.mikepenz.markdown.utils.resolveImageAlt
import com.vabotham.core.MarkdownEdits
import com.vabotham.shared.resources.Res
import com.vabotham.shared.resources.markdown_alert_label
import com.vabotham.shared.resources.markdown_code_block_label
import com.vabotham.shared.resources.markdown_copy_code_label
import com.vabotham.shared.resources.ui_nothing_to_preview_yet
import com.vabotham.shared.resources.ui_quote
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.blendOver
import com.vabotham.shared.ui.theme.ensureAccentContrast
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.jetbrains.compose.resources.stringResource

/**
 * Safe Markdown preview: pure Compose rendering (no WebView/raw HTML/JS), links restricted to
 * http(s), remote images disabled, and localized accessibility labels.
 */
@Composable
fun MarkdownPreview(
    markdown: String,
    linkColor: Color,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    val emptyText = stringResource(Res.string.ui_nothing_to_preview_yet)
    val uiQuote = stringResource(Res.string.ui_quote)
    val codeBlockLabel = stringResource(Res.string.markdown_code_block_label)
    val copyCodeLabel = stringResource(Res.string.markdown_copy_code_label)
    val alertLabel = stringResource(Res.string.markdown_alert_label)
    if (markdown.isBlank()) {
        Text(
            text = emptyText,
            color = c.textMuted,
            fontSize = 13.sp,
            modifier = modifier,
        )
        return
    }

    val normalizedMarkdown = remember(markdown) { normalizeMarkdownLineEndings(markdown) }
    val state = remember(normalizedMarkdown) {
        parseMarkdown(
            content = normalizedMarkdown,
            referenceLinkHandler = NormalizingReferenceLinkHandler(),
        )
    }
    val currentOnOpenLink by rememberUpdatedState(onOpenLink)
    val previewSurface = blendOver(c.surfaceAlt.copy(alpha = 0.45f), c.surface)
    val accessibleLink = ensureAccentContrast(linkColor, previewSurface, 4.5f)
    val linkSpanStyle = SpanStyle(color = accessibleLink, textDecoration = TextDecoration.Underline)
    val linkStyles = TextLinkStyles(style = linkSpanStyle)
    val codeSpanStyle = SpanStyle(
        fontFamily = FontFamily.Monospace,
        background = c.surfaceAlt,
        color = c.textPrimary,
    )
    val highlightSpanStyle = SpanStyle(color = c.textPrimary, background = c.accentSoft)
    val bodyStyle = TextStyle(color = c.textSecondary, fontSize = 13.sp)
    val typography = markdownTypography(
        h1 = TextStyle(color = c.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold),
        h2 = TextStyle(color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold),
        h3 = TextStyle(color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
        h4 = TextStyle(color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        h5 = TextStyle(color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium),
        h6 = TextStyle(color = c.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
        text = bodyStyle,
        code = TextStyle(color = c.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp),
        inlineCode = TextStyle(color = c.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        quote = bodyStyle.copy(fontStyle = FontStyle.Italic),
        paragraph = bodyStyle,
        ordered = bodyStyle,
        bullet = bodyStyle,
        list = bodyStyle,
        textLink = linkStyles,
        table = bodyStyle,
        alertTitle = bodyStyle.copy(fontWeight = FontWeight.Bold),
    )
    val colors = markdownColor(
        text = c.textSecondary,
        codeBackground = c.surfaceAlt,
        inlineCodeBackground = c.surfaceAlt,
        dividerColor = c.borderSubtle,
        tableBackground = c.surfaceAlt,
        darkTheme = c.dark,
        highlightText = c.textPrimary,
        highlightBackground = c.accentSoft,
    )
    val padding = markdownPadding(
        block = 5.dp,
        list = 2.dp,
        listItemTop = 2.dp,
        listItemBottom = 2.dp,
        listIndent = 12.dp,
        codeBlock = PaddingValues(8.dp),
    )
    val dimens = markdownDimens(blockQuoteThickness = 2.dp)

    val handler = state.referenceLinkHandler
    val settingsHolder = remember(handler) { AnnotatorSettingsHolder() }
    val annotator = remember(handler, linkSpanStyle, accessibleLink) {
        markdownAnnotator { content, child ->
            val settings = settingsHolder.settings ?: return@markdownAnnotator false
            appendAnnotatedNode(
                content = content,
                child = child,
                settings = settings,
                linkStyle = linkSpanStyle,
                onOpenLink = { currentOnOpenLink(it) },
            )
        }
    }
    remember(annotator, handler, linkStyles, codeSpanStyle, highlightSpanStyle) {
        DefaultAnnotatorSettings(
            linkTextSpanStyle = linkStyles,
            codeSpanStyle = codeSpanStyle,
            annotator = annotator,
            referenceLinkHandler = handler,
            highlightSpanStyle = highlightSpanStyle,
        ).also { settingsHolder.settings = it }
    }

    val components = remember(c, uiQuote, codeBlockLabel) {
        markdownComponents(
            blockQuote = { model -> PreviewBlockQuote(model) },
            orderedList = { model -> PreviewList(model, ordered = true) },
            unorderedList = { model -> PreviewList(model, ordered = false) },
            image = { model -> PreviewImage(model) },
            inlineImage = { },
            table = { model -> PreviewLiteralSource(model) },
            alert = { model -> PreviewLiteralSource(model) },
            checkbox = { model -> PreviewCheckbox(model) },
            codeFence = { model -> PreviewCodeBlock(codeFenceText(model.content, model.node), codeBlockLabel) },
            codeBlock = { model -> PreviewCodeBlock(codeBlockText(model.content, model.node), codeBlockLabel) },
            custom = { type, model -> PreviewCustomComponent(type, model) },
        )
    }
    val uriHandler = remember {
        SafeMarkdownUriHandler { raw ->
            val normalized = MarkdownEdits.normalizeHttpUrl(raw)
            if (normalized != null) currentOnOpenLink(normalized)
        }
    }
    val a11yLabels = remember(uiQuote, codeBlockLabel, copyCodeLabel, alertLabel) {
        previewMarkdownA11yLabels(
            blockquote = uiQuote,
            codeBlock = codeBlockLabel,
            copyCode = copyCodeLabel,
            alert = alertLabel,
        )
    }

    val body: @Composable () -> Unit = {
        when (state) {
            is State.Error -> Text(
                text = normalizedMarkdown,
                style = bodyStyle,
                modifier = modifier,
            )
            is State.Loading -> Unit
            is State.Success -> Markdown(
                state = state,
                colors = colors,
                typography = typography,
                modifier = modifier.fillMaxWidth(),
                padding = padding,
                dimens = dimens,
                imageTransformer = remember { NoOpImageTransformerImpl() },
                annotator = annotator,
                components = components,
                animations = markdownAnimations(animateTextSize = { this }),
                success = { successState, successComponents, successModifier ->
                    Column(modifier = successModifier) {
                        successState.node.children.forEach { node ->
                            if (previewIsRootNodeVisible(node)) {
                                MarkdownElement(
                                    node = node,
                                    components = successComponents,
                                    content = successState.content,
                                )
                            }
                        }
                    }
                },
            )
        }
    }

    CompositionLocalProvider(
        LocalUriHandler provides uriHandler,
        LocalMarkdownA11yLabels provides a11yLabels,
    ) {
        body()
    }
}

internal class AnnotatorSettingsHolder {
    var settings: AnnotatorSettings? = null
}

internal class NormalizingReferenceLinkHandler : ReferenceLinkHandler {
    private val delegate = ReferenceLinkHandlerImpl()

    override fun store(label: String, destination: String?) {
        delegate.store(normalizeHandlerLabel(label), destination)
    }

    override fun find(label: String): String = delegate.find(normalizeHandlerLabel(label))

    private fun normalizeHandlerLabel(label: String): String {
        val trimmed = label.trim()
        val content = if (trimmed.length >= 2 && trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }
        return MarkdownEdits.normalizeReferenceLabelContent(content)
    }
}

internal class SafeMarkdownUriHandler(private val onOpen: (String) -> Unit) : UriHandler {
    override fun openUri(uri: String) {
        MarkdownEdits.normalizeHttpUrl(uri)?.let(onOpen)
    }
}

internal fun AnnotatedString.Builder.appendAnnotatedNode(
    content: String,
    child: ASTNode,
    settings: AnnotatorSettings,
    linkStyle: SpanStyle,
    onOpenLink: (String) -> Unit,
): Boolean {
    return when (child.type) {
        MarkdownElementTypes.IMAGE -> {
            val alt = child.resolveImageAlt(content)
            if (!alt.isNullOrBlank()) append(alt)
            true
        }
        MarkdownTokenTypes.HTML_TAG -> {
            append(child.getTextInNode(content).toString())
            true
        }
        MarkdownTokenTypes.HTML_BLOCK_CONTENT -> {
            append(child.getTextInNode(content).toString())
            true
        }
        MarkdownElementTypes.HTML_BLOCK -> {
            append(child.getTextInNode(content).toString())
            true
        }
        MarkdownTokenTypes.EMAIL_AUTOLINK -> {
            append(child.getUnescapedTextInNode(content))
            true
        }
        GFMTokenTypes.CHECK_BOX -> {
            append(child.getTextInNode(content).toString())
            true
        }
        GFMTokenTypes.GFM_AUTOLINK -> {
            appendAutoLinkToken(content, child, linkStyle, onOpenLink)
            true
        }
        MarkdownElementTypes.AUTOLINK -> {
            appendAngleAutoLink(content, child, linkStyle, onOpenLink)
            true
        }
        MarkdownElementTypes.INLINE_LINK -> {
            appendInlineLink(content, child, settings, linkStyle, onOpenLink)
            true
        }
        MarkdownElementTypes.FULL_REFERENCE_LINK,
        MarkdownElementTypes.SHORT_REFERENCE_LINK -> {
            appendReferenceLink(content, child, settings, linkStyle, onOpenLink)
            true
        }
        else -> false
    }
}

private fun AnnotatedString.Builder.appendAutoLinkToken(
    content: String,
    node: ASTNode,
    linkStyle: SpanStyle,
    onOpenLink: (String) -> Unit,
) {
    val raw = node.getUnescapedTextInNode(content)
    if (hasLinkAncestor(node)) {
        append(raw)
        return
    }
    val normalized = MarkdownEdits.normalizeHttpUrl(raw) ?: run {
        append(raw)
        return
    }
    val start = length
    pushStyle(linkStyle)
    append(raw)
    pop()
    addLink(
        LinkAnnotation.Clickable(
            tag = normalized,
            styles = TextLinkStyles(style = linkStyle),
            linkInteractionListener = { onOpenLink(normalized) },
        ),
        start,
        length,
    )
}

private fun AnnotatedString.Builder.appendAngleAutoLink(
    content: String,
    node: ASTNode,
    linkStyle: SpanStyle,
    onOpenLink: (String) -> Unit,
) {
    val target = node.children.firstOrNull { it.type == MarkdownTokenTypes.AUTOLINK } ?: node
    val raw = target.getUnescapedTextInNode(content)
    if (hasLinkAncestor(node)) {
        append(raw)
        return
    }
    val normalized = MarkdownEdits.normalizeHttpUrl(raw)
    if (normalized != null) {
        val start = length
        pushStyle(linkStyle)
        append(raw)
        pop()
        addLink(
            LinkAnnotation.Clickable(
                tag = normalized,
                styles = TextLinkStyles(style = linkStyle),
                linkInteractionListener = { onOpenLink(normalized) },
            ),
            start,
            length,
        )
    } else {
        append(raw)
    }
}

private fun AnnotatedString.Builder.appendInlineLink(
    content: String,
    node: ASTNode,
    settings: AnnotatorSettings,
    linkStyle: SpanStyle,
    onOpenLink: (String) -> Unit,
) {
    val linkText = node.findChildOfType(MarkdownElementTypes.LINK_TEXT)
    val labelChildren = linkText?.let(::innerChildren).orEmpty()
    if (hasLinkAncestor(node)) {
        appendNestedLinkPlain(content, node, labelChildren, settings)
        return
    }
    val angleChild = node.children.firstOrNull {
        it.type == MarkdownElementTypes.AUTOLINK || it.type == MarkdownTokenTypes.AUTOLINK
    }
    val destination = if (angleChild != null) {
        angleChild.getUnescapedTextInNode(content)
    } else {
        node.findChildOfType(MarkdownElementTypes.LINK_DESTINATION)?.getUnescapedTextInNode(content)
    }
    val normalized = destination?.let { stripAngleBrackets(it) }?.let { MarkdownEdits.normalizeHttpUrl(it) }
    appendParsedLink(labelChildren, normalized, content, settings, linkStyle, onOpenLink)
}

private fun AnnotatedString.Builder.appendReferenceLink(
    content: String,
    node: ASTNode,
    settings: AnnotatorSettings,
    linkStyle: SpanStyle,
    onOpenLink: (String) -> Unit,
) {
    val isFull = node.type == MarkdownElementTypes.FULL_REFERENCE_LINK
    val labelNode = node.findChildOfType(MarkdownElementTypes.LINK_LABEL)
    val linkText = node.findChildOfType(MarkdownElementTypes.LINK_TEXT)
    val labelChildren = if (isFull) {
        linkText?.let(::innerChildren).orEmpty()
    } else {
        labelNode?.let(::innerChildren).orEmpty()
    }
    if (hasLinkAncestor(node)) {
        appendNestedLinkPlain(content, node, labelChildren, settings)
        return
    }
    val rawLabel = labelNode?.getUnescapedTextInNode(content).orEmpty()
    val destination = settings.referenceLinkHandler?.find(rawLabel)?.takeIf { it.isNotEmpty() }
    val normalized = destination?.let { stripAngleBrackets(it) }?.let { MarkdownEdits.normalizeHttpUrl(it) }
    if (labelChildren.isEmpty()) {
        val fallback = node.getUnescapedTextInNode(content)
        append(fallback)
    } else {
        appendParsedLink(labelChildren, normalized, content, settings, linkStyle, onOpenLink)
    }
}

private fun AnnotatedString.Builder.appendNestedLinkPlain(
    content: String,
    node: ASTNode,
    labelChildren: List<ASTNode>,
    settings: AnnotatorSettings,
) {
    if (labelChildren.isNotEmpty()) {
        buildMarkdownAnnotatedString(content, labelChildren, settings)
    } else {
        append(node.getUnescapedTextInNode(content))
    }
}

private fun AnnotatedString.Builder.appendParsedLink(
    labelChildren: List<ASTNode>,
    normalizedDestination: String?,
    content: String,
    settings: AnnotatorSettings,
    linkStyle: SpanStyle,
    onOpenLink: (String) -> Unit,
) {
    if (normalizedDestination == null) {
        if (labelChildren.isNotEmpty()) {
            buildMarkdownAnnotatedString(content, labelChildren, settings)
        }
        return
    }
    val start = length
    pushStyle(linkStyle)
    buildMarkdownAnnotatedString(content, labelChildren, settings)
    pop()
    val end = length
    if (end > start) {
        addLink(
            LinkAnnotation.Clickable(
                tag = normalizedDestination,
                styles = TextLinkStyles(style = linkStyle),
                linkInteractionListener = { onOpenLink(normalizedDestination) },
            ),
            start,
            end,
        )
    }
}

private fun hasLinkAncestor(node: ASTNode): Boolean {
    var parent = node.parent
    while (parent != null) {
        when (parent.type) {
            MarkdownElementTypes.INLINE_LINK,
            MarkdownElementTypes.FULL_REFERENCE_LINK,
            MarkdownElementTypes.SHORT_REFERENCE_LINK,
            MarkdownElementTypes.LINK_TEXT,
            MarkdownElementTypes.LINK_LABEL -> return true
        }
        parent = parent.parent
    }
    return false
}

private fun innerChildren(node: ASTNode): List<ASTNode> {
    val children = node.children
    return if (children.size >= 2) children.subList(1, children.size - 1) else children
}

private fun stripAngleBrackets(raw: String): String {
    val trimmed = raw.trim()
    return if (trimmed.length >= 2 && trimmed.startsWith("<") && trimmed.endsWith(">")) {
        trimmed.substring(1, trimmed.length - 1)
    } else {
        trimmed
    }
}

internal fun previewMarkdownA11yLabels(
    blockquote: String,
    codeBlock: String,
    copyCode: String,
    alert: String,
): MarkdownA11yLabels = MarkdownA11yLabels(
    blockquote = blockquote,
    codeBlock = codeBlock,
    codeBlockWithLanguage = { codeBlock },
    codeLanguage = { codeBlock },
    codeFallbackLanguage = codeBlock,
    copyCode = copyCode,
    alert = { alert },
)

internal fun previewQuoteTypography(
    base: MarkdownTypography,
    quoteColor: Color,
): DefaultMarkdownTypography {
    fun quoteStyle(style: TextStyle) = style.copy(color = quoteColor, fontStyle = FontStyle.Italic)
    return DefaultMarkdownTypography(
        h1 = quoteStyle(base.h1),
        h2 = quoteStyle(base.h2),
        h3 = quoteStyle(base.h3),
        h4 = quoteStyle(base.h4),
        h5 = quoteStyle(base.h5),
        h6 = quoteStyle(base.h6),
        text = quoteStyle(base.text),
        quote = quoteStyle(base.quote),
        code = base.code,
        inlineCode = base.inlineCode,
        paragraph = quoteStyle(base.paragraph),
        ordered = quoteStyle(base.ordered),
        bullet = quoteStyle(base.bullet),
        list = quoteStyle(base.list),
        textLink = base.textLink,
        table = base.table,
        alertTitle = base.alertTitle,
    )
}

internal fun previewQuoteBarStyle(base: TextStyle, borderColor: Color): TextStyle =
    base.copy(color = borderColor, fontStyle = FontStyle.Italic)

@Composable
private fun PreviewBlockQuote(model: MarkdownComponentModel) {
    val c = KntTheme.colors
    val base = LocalMarkdownTypography.current
    val quoteTypography = previewQuoteTypography(base, c.textSecondary)
    CompositionLocalProvider(LocalMarkdownTypography provides quoteTypography) {
        MarkdownBlockQuote(
            content = model.content,
            node = model.node,
            style = previewQuoteBarStyle(base.quote, c.borderStrong),
        )
    }
}

private val LocalPreviewListDepth = androidx.compose.runtime.compositionLocalOf { 0 }

internal enum class PreviewCustomDisposition { Suppress, LiteralSource, Recurse, RawLeaf }

internal fun previewIsRootNodeVisible(node: ASTNode): Boolean =
    previewCustomDisposition(node.type, node) != PreviewCustomDisposition.Suppress

internal fun previewCustomDisposition(type: IElementType, node: ASTNode): PreviewCustomDisposition = when (type) {
    MarkdownElementTypes.HTML_BLOCK -> PreviewCustomDisposition.LiteralSource
    MarkdownElementTypes.LINK_DEFINITION,
    MarkdownTokenTypes.BLOCK_QUOTE,
    MarkdownTokenTypes.WHITE_SPACE,
    MarkdownTokenTypes.EOL,
    MarkdownTokenTypes.LIST_BULLET,
    MarkdownTokenTypes.LIST_NUMBER,
    GFMTokenTypes.CHECK_BOX,
    -> PreviewCustomDisposition.Suppress
    else -> if (node.children.isEmpty()) PreviewCustomDisposition.RawLeaf else PreviewCustomDisposition.Recurse
}

internal fun previewListContentChildren(item: ASTNode): List<ASTNode> =
    item.children.filterNot { child ->
        when (child.type) {
            MarkdownTokenTypes.LIST_BULLET,
            MarkdownTokenTypes.LIST_NUMBER,
            MarkdownTokenTypes.WHITE_SPACE,
            MarkdownTokenTypes.EOL,
            MarkdownTokenTypes.BLOCK_QUOTE,
            GFMTokenTypes.CHECK_BOX,
            -> true
            else -> false
        }
    }

internal fun previewCheckboxText(content: String, node: ASTNode): String =
    if (node.getTextInNode(content).toString().contains("[x]", ignoreCase = true)) "[x]" else "[ ]"

internal fun previewListOrderedPrefix(ordered: Boolean, index: Int, initialNumber: Int): String? =
    if (ordered) "${initialNumber + index}. " else null

internal fun previewListInitialNumber(itemNodes: List<ASTNode>, content: String): Int =
    itemNodes.firstOrNull()
        ?.children
        ?.firstOrNull()
        ?.getTextInNode(content)
        ?.takeWhile(Char::isDigit)
        ?.toString()
        ?.toIntOrNull()
        ?: 1

@Composable
private fun PreviewList(model: MarkdownComponentModel, ordered: Boolean) {
    val c = KntTheme.colors
    val padding = LocalMarkdownPadding.current
    val components = LocalMarkdownComponents.current
    val typography = LocalMarkdownTypography.current
    val depth = LocalPreviewListDepth.current
    val content = model.content
    val itemNodes = model.node.children.filter { it.type == MarkdownElementTypes.LIST_ITEM }
    if (itemNodes.isEmpty()) return
    val initialNumber = if (ordered) previewListInitialNumber(itemNodes, content) else 1
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (depth == 0) {
                    Modifier.semantics {
                        collectionInfo = CollectionInfo(rowCount = itemNodes.size, columnCount = 1)
                    }
                } else {
                    Modifier
                },
            )
            .padding(
                start = padding.listIndent * depth,
                top = padding.list,
                bottom = padding.list,
            ),
    ) {
        itemNodes.forEachIndexed { index, item ->
            val checkboxNode = item.children.getOrNull(1)?.takeIf { it.type == GFMTokenTypes.CHECK_BOX }
            val orderedPrefix = previewListOrderedPrefix(ordered, index, initialNumber)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        collectionItemInfo = CollectionItemInfo(
                            rowIndex = index,
                            rowSpan = 1,
                            columnIndex = 0,
                            columnSpan = 1,
                        )
                    }
                    .padding(top = padding.listItemTop, bottom = padding.listItemBottom),
                verticalAlignment = Alignment.Top,
            ) {
                Row(
                    modifier = Modifier.widthIn(min = if (ordered) 22.dp else 14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    if (orderedPrefix != null) {
                        Text(
                            text = orderedPrefix,
                            style = typography.ordered,
                            color = c.textSecondary,
                        )
                    }
                    if (checkboxNode != null) {
                        val checkbox = components.checkbox
                        checkbox(MarkdownComponentModel(content, checkboxNode, typography))
                        Spacer(Modifier.width(4.dp))
                    } else if (!ordered) {
                        Text(
                            text = "• ",
                            style = typography.bullet,
                            color = c.textSecondary,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    CompositionLocalProvider(LocalPreviewListDepth provides depth + 1) {
                        previewListContentChildren(item).forEach { child ->
                            MarkdownElement(
                                node = child,
                                components = components,
                                content = content,
                                includeSpacer = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewImage(model: MarkdownComponentModel) {
    val alt = model.node.resolveImageAlt(model.content)
    if (!alt.isNullOrBlank()) {
        Text(text = alt, style = model.typography.paragraph)
    }
}

@Composable
private fun PreviewCheckbox(model: MarkdownComponentModel) {
    Text(
        text = previewCheckboxText(model.content, model.node),
        style = model.typography.text.copy(fontFamily = FontFamily.Monospace),
    )
}

@Composable
private fun PreviewLiteralSource(model: MarkdownComponentModel) {
    val content = model.content
    val start = model.node.startOffset.coerceIn(0, content.length)
    val end = model.node.endOffset.coerceIn(start, content.length)
    val raw = content.substring(start, end).trim()
    if (raw.isNotEmpty()) {
        Text(
            text = raw,
            style = model.typography.paragraph,
            color = KntTheme.colors.textSecondary,
        )
    }
}

@Composable
private fun PreviewCodeBlock(code: String, contentDescription: String) {
    val c = KntTheme.colors
    val typography = LocalMarkdownTypography.current
    val scrollState = rememberScrollState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(c.surfaceAlt)
            .border(1.dp, c.borderSubtle, RoundedCornerShape(6.dp))
            .semantics { this.contentDescription = contentDescription }
            .pointerInput(Unit) {
                // Keep taps on code inside Preview instead of triggering the parent tap-to-edit gesture.
                detectTapGestures { }
            },
    ) {
        Text(
            text = code,
            style = typography.code.copy(color = c.textPrimary, fontFamily = FontFamily.Monospace),
            modifier = Modifier
                .fillMaxWidth()
                .kntHorizontalScrollbar(scrollState)
                .horizontalScroll(scrollState)
                .padding(8.dp),
        )
    }
}

internal fun normalizeMarkdownLineEndings(markdown: String): String =
    if ('\r' !in markdown) markdown else markdown.replace("\r\n", "\n").replace('\r', '\n')

internal fun codeFenceText(content: String, node: ASTNode): String {
    val children = node.children
    val openingLineEnd = children.indexOfFirst { it.type == MarkdownTokenTypes.EOL }
    if (openingLineEnd < 0) return ""
    val hasClosingFence = children.lastOrNull()?.type == MarkdownTokenTypes.CODE_FENCE_END
    val contentEnd = if (hasClosingFence) children.lastIndex else children.size
    val builder = StringBuilder()
    for (index in openingLineEnd + 1 until contentEnd) {
        val child = children[index]
        when (child.type) {
            MarkdownTokenTypes.CODE_FENCE_CONTENT -> builder.append(child.getTextInNode(content))
            MarkdownTokenTypes.EOL -> builder.append('\n')
            MarkdownTokenTypes.BLOCK_QUOTE,
            MarkdownTokenTypes.WHITE_SPACE,
            -> Unit
            else -> if (child.children.isEmpty()) builder.append(child.getTextInNode(content))
        }
    }
    val raw = builder.toString().removeOneTrailingLineBreak()
    val openingFence = children.firstOrNull { it.type == MarkdownTokenTypes.CODE_FENCE_START }
    val fenceIndent = openingFence?.getTextInNode(content)?.toString()?.let(::leadingIndentColumns) ?: 0
    return stripIndentColumnsPerLine(raw, fenceIndent)
}

internal fun codeBlockText(content: String, node: ASTNode): String {
    if (node.children.isEmpty()) return ""
    val builder = StringBuilder()
    for (child in node.children) {
        when (child.type) {
            MarkdownTokenTypes.CODE_LINE -> builder.append(child.getTextInNode(content))
            MarkdownTokenTypes.EOL -> builder.append('\n')
            MarkdownTokenTypes.BLOCK_QUOTE,
            MarkdownTokenTypes.WHITE_SPACE,
            -> Unit
            else -> if (child.children.isEmpty()) builder.append(child.getTextInNode(content))
        }
    }
    return stripIndentColumnsPerLine(builder.toString().removeOneTrailingLineBreak(), 4)
}

private fun String.removeOneTrailingLineBreak(): String = when {
    endsWith("\r\n") -> dropLast(2)
    endsWith('\n') || endsWith('\r') -> dropLast(1)
    else -> this
}

private fun leadingIndentColumns(line: String): Int {
    var columns = 0
    for (ch in line) {
        when (ch) {
            ' ' -> columns++
            '\t' -> columns = ((columns / 4) + 1) * 4
            else -> return columns
        }
    }
    return columns
}

private fun stripIndentColumnsPerLine(text: String, maxColumns: Int): String {
    if (maxColumns <= 0 || text.isEmpty()) return text
    return text.split('\n').joinToString("\n") { line -> stripIndentColumns(line, maxColumns) }
}

private fun stripIndentColumns(line: String, maxColumns: Int): String {
    if (maxColumns <= 0 || line.isEmpty()) return line
    var columns = 0
    var index = 0
    while (index < line.length && columns < maxColumns) {
        when (line[index]) {
            ' ' -> {
                columns++
                index++
            }
            '\t' -> {
                val tabWidth = 4 - (columns % 4)
                val remaining = maxColumns - columns
                if (tabWidth <= remaining) {
                    columns += tabWidth
                    index++
                } else {
                    return " ".repeat(tabWidth - remaining) + line.substring(index + 1)
                }
            }
            else -> break
        }
    }
    return line.substring(index)
}

internal fun previewCustomRawText(content: String, type: IElementType, node: ASTNode): String? {
    val start = node.startOffset.coerceIn(0, content.length)
    val end = node.endOffset.coerceIn(start, content.length)
    return when (previewCustomDisposition(type, node)) {
        PreviewCustomDisposition.LiteralSource,
        PreviewCustomDisposition.RawLeaf,
        -> {
            val raw = content.substring(start, end)
            val rendered = if (type == MarkdownElementTypes.HTML_BLOCK) raw.trim() else raw
            rendered.ifEmpty { null }
        }
        PreviewCustomDisposition.Suppress,
        PreviewCustomDisposition.Recurse,
        -> null
    }
}

internal fun previewCustomRecursionChildren(type: IElementType, node: ASTNode): List<ASTNode> =
    if (previewCustomDisposition(type, node) == PreviewCustomDisposition.Recurse) node.children else emptyList()

@Composable
private fun PreviewCustomComponent(type: IElementType, model: MarkdownComponentModel) {
    val content = model.content
    val node = model.node
    when (previewCustomDisposition(type, node)) {
        PreviewCustomDisposition.Suppress -> return
        PreviewCustomDisposition.LiteralSource,
        PreviewCustomDisposition.RawLeaf,
        -> {
            val rendered = previewCustomRawText(content, type, node) ?: return
            Text(
                text = rendered,
                style = model.typography.paragraph,
                color = KntTheme.colors.textSecondary,
            )
        }
        PreviewCustomDisposition.Recurse -> {
            val components = LocalMarkdownComponents.current
            previewCustomRecursionChildren(type, node).forEach { child ->
                MarkdownElement(
                    node = child,
                    components = components,
                    content = content,
                    includeSpacer = false,
                )
            }
        }
    }
}
