package com.vabotham.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.stringResource
import com.vabotham.core.MarkdownParser
import com.vabotham.core.MdBlock
import com.vabotham.core.MdInline
import com.vabotham.shared.ui.theme.KntTheme

/**
 * Safe Markdown preview (DEV-S5): builds AnnotatedString spans only — never interprets raw HTML
 * or executes content. Links are clickable and forwarded to the external-browser callback.
 */
@Composable
fun MarkdownPreview(
    markdown: String,
    linkColor: Color,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    val blocks = remember(markdown) { MarkdownParser.parseBlocks(markdown) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (blocks.isEmpty()) {
            Text(
                text = stringResource(Res.string.ui_nothing_to_preview_yet),
                color = c.textMuted,
                fontSize = 13.sp,
            )
            return@Column
        }
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Heading -> {
                    val fontSize = when (block.level) {
                        1 -> 18.sp
                        2 -> 16.sp
                        else -> 14.sp
                    }
                    val weight = if (block.level <= 2) FontWeight.Bold else FontWeight.SemiBold
                    val base = SpanStyle(
                        color = c.textPrimary,
                        fontSize = fontSize,
                        fontWeight = weight,
                    )
                    Text(
                        text = buildMarkdownInline(
                            inlines = block.inlines,
                            baseStyle = base,
                            codeBackground = c.surfaceAlt,
                            codeColor = c.textPrimary,
                            linkColor = linkColor,
                            onOpenLink = onOpenLink,
                        ),
                    )
                }

                is MdBlock.Paragraph -> {
                    val base = SpanStyle(color = c.textSecondary, fontSize = 13.sp)
                    Text(
                        text = buildMarkdownInline(
                            inlines = block.inlines,
                            baseStyle = base,
                            codeBackground = c.surfaceAlt,
                            codeColor = c.textPrimary,
                            linkColor = linkColor,
                            onOpenLink = onOpenLink,
                        ),
                    )
                }

                is MdBlock.Bullet -> {
                    val base = SpanStyle(color = c.textSecondary, fontSize = 13.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text("•", color = c.textSecondary, fontSize = 13.sp)
                        Text(
                            text = buildMarkdownInline(
                                inlines = block.inlines,
                                baseStyle = base,
                                codeBackground = c.surfaceAlt,
                                codeColor = c.textPrimary,
                                linkColor = linkColor,
                                onOpenLink = onOpenLink,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is MdBlock.Numbered -> {
                    val base = SpanStyle(color = c.textSecondary, fontSize = 13.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = block.marker,
                            color = c.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.widthIn(min = 18.dp),
                        )
                        Text(
                            text = buildMarkdownInline(
                                inlines = block.inlines,
                                baseStyle = base,
                                codeBackground = c.surfaceAlt,
                                codeColor = c.textPrimary,
                                linkColor = linkColor,
                                onOpenLink = onOpenLink,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                is MdBlock.Quote -> {
                    val base = SpanStyle(
                        color = c.textSecondary,
                        fontSize = 13.sp,
                        fontStyle = FontStyle.Italic,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(c.borderStrong, RoundedCornerShape(1.dp)),
                        )
                        Text(
                            text = buildMarkdownInline(
                                inlines = block.inlines,
                                baseStyle = base,
                                codeBackground = c.surfaceAlt,
                                codeColor = c.textPrimary,
                                linkColor = linkColor,
                                onOpenLink = onOpenLink,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

private fun buildMarkdownInline(
    inlines: List<MdInline>,
    baseStyle: SpanStyle,
    codeBackground: Color,
    codeColor: Color,
    linkColor: Color,
    onOpenLink: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    pushStyle(baseStyle)
    appendMarkdownInlines(this, inlines, baseStyle, codeBackground, codeColor, linkColor, onOpenLink)
    pop()
}

private fun appendMarkdownInlines(
    builder: AnnotatedString.Builder,
    inlines: List<MdInline>,
    style: SpanStyle,
    codeBackground: Color,
    codeColor: Color,
    linkColor: Color,
    onOpenLink: (String) -> Unit,
) {
    inlines.forEach { inline ->
        when (inline) {
            is MdInline.Text -> builder.append(inline.value)

            is MdInline.Bold -> {
                val merged = style.merge(SpanStyle(fontWeight = FontWeight.Bold))
                builder.pushStyle(merged)
                appendMarkdownInlines(builder, inline.children, merged, codeBackground, codeColor, linkColor, onOpenLink)
                builder.pop()
            }

            is MdInline.Italic -> {
                val merged = style.merge(SpanStyle(fontStyle = FontStyle.Italic))
                builder.pushStyle(merged)
                appendMarkdownInlines(builder, inline.children, merged, codeBackground, codeColor, linkColor, onOpenLink)
                builder.pop()
            }

            is MdInline.Strike -> {
                val merged = style.merge(SpanStyle(textDecoration = TextDecoration.LineThrough))
                builder.pushStyle(merged)
                appendMarkdownInlines(builder, inline.children, merged, codeBackground, codeColor, linkColor, onOpenLink)
                builder.pop()
            }

            is MdInline.Code -> {
                val merged = style.merge(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = codeBackground,
                        color = codeColor,
                    ),
                )
                builder.pushStyle(merged)
                builder.append(inline.value)
                builder.pop()
            }

            is MdInline.Link -> {
                val linkStyle = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                val merged = style.merge(linkStyle)
                val start = builder.length
                builder.pushStyle(merged)
                appendMarkdownInlines(builder, inline.children, merged, codeBackground, codeColor, linkColor, onOpenLink)
                builder.pop()
                val end = builder.length
                if (end > start) {
                    builder.addLink(
                        LinkAnnotation.Clickable(
                            tag = inline.url,
                            styles = TextLinkStyles(style = linkStyle),
                            linkInteractionListener = { onOpenLink(inline.url) },
                        ),
                        start,
                        end,
                    )
                }
            }
        }
    }
}
