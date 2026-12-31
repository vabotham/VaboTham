package com.vabotham.shared.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.stringResource
import com.vabotham.shared.ui.theme.KntAccentPresets
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.onAccentColor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.vabotham.shared.ui.theme.KntMotion
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.KntSizes

fun parseHexColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    val cleaned = hex.trim().removePrefix("#")
    if (cleaned.length != 6) return fallback
    val v = cleaned.toLongOrNull(16) ?: return fallback
    return Color(
        red = ((v shr 16) and 0xFF).toInt() / 255f,
        green = ((v shr 8) and 0xFF).toInt() / 255f,
        blue = (v and 0xFF).toInt() / 255f,
    )
}

private fun colorToHex(color: Color): String {
    fun byteHex(v: Float): String {
        val n = (v.coerceIn(0f, 1f) * 255f).roundToInt()
        val s = n.toString(16).uppercase()
        return if (s.length == 1) "0$s" else s
    }
    return "#" + byteHex(color.red) + byteHex(color.green) + byteHex(color.blue)
}

private fun rgbToHsl(color: Color): Triple<Float, Float, Float> {
    val r = color.red
    val g = color.green
    val b = color.blue
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val l = (maxC + minC) / 2f
    if (maxC == minC) return Triple(238f, 0.72f, l.coerceIn(0.25f, 0.78f))
    val d = maxC - minC
    val s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
    val h = when (maxC) {
        r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
        g -> ((b - r) / d + 2f) * 60f
        else -> ((r - g) / d + 4f) * 60f
    }
    return Triple(h.coerceIn(0f, 359.5f), s.coerceIn(0.15f, 1f), l.coerceIn(0.25f, 0.78f))
}

/**
 * Compact grid of 18 curated circular color dots + inline HSL custom color picker.
 * Never displays raw hex codes (.llm/FEATURE.md §4).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccentSwatchPicker(
    selectedHex: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    allowNone: Boolean = false,
    enabled: Boolean = true,
    onAfterSelect: (() -> Unit)? = null,
) {
    val c = KntTheme.colors
    val reducedMotion = KntTheme.reducedMotion
    val customColorLabel = stringResource(Res.string.ui_custom_color)
    var customOpen by remember { mutableStateOf(false) }
    var hue by remember { mutableFloatStateOf(238f) }
    var sat by remember { mutableFloatStateOf(0.72f) }
    var light by remember { mutableFloatStateOf(0.56f) }

    val isCustomSelected = !selectedHex.isNullOrBlank() &&
        selectedHex.trim().length == 7 &&
        KntAccentPresets.none { it.hex.equals(selectedHex.trim(), ignoreCase = true) }

    val previewColor = Color.hsl(hue, sat, light)
    val dotSize = 28.dp
    val touchSize = KntSizes.touchTarget

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (allowNone) {
                val selected = selectedHex.isNullOrBlank()
                val defaultLabel = stringResource(Res.string.color_default)
                Box(
                    modifier = Modifier
                        .size(touchSize)
                        .clip(CircleShape)
                        .clickable(enabled = enabled) {
                            customOpen = false
                            onSelect(null)
                            onAfterSelect?.invoke()
                        }
                        .semantics { contentDescription = defaultLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(dotSize)
                            .clip(CircleShape)
                            .background(c.accent)
                            .then(
                                if (selected) Modifier.border(2.dp, c.textPrimary, CircleShape)
                                else Modifier,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                painter = painterResource(KntIcons.Check),
                                contentDescription = null,
                                tint = onAccentColor(c.accent),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            KntAccentPresets.forEach { preset ->
                val selected = selectedHex?.equals(preset.hex, ignoreCase = true) == true
                val presetLabel = accentPresetLabel(preset.name)
                Box(
                    modifier = Modifier
                        .size(touchSize)
                        .clip(CircleShape)
                        .clickable(enabled = enabled) {
                            customOpen = false
                            onSelect(preset.hex)
                            onAfterSelect?.invoke()
                        }
                        .semantics { contentDescription = presetLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(dotSize)
                            .clip(CircleShape)
                            .background(preset.color)
                            .then(
                                if (selected) Modifier.border(2.dp, c.textPrimary, CircleShape)
                                else Modifier,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                painter = painterResource(KntIcons.Check),
                                contentDescription = null,
                                tint = onAccentColor(preset.color),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            // Custom color picker toggle button
            if (enabled) {
                val customBg = if (isCustomSelected) parseHexColor(selectedHex, c.accent) else c.surfaceAlt
                Box(
                    modifier = Modifier
                        .size(touchSize)
                        .clip(CircleShape)
                        .clickable {
                            if (!customOpen) {
                                val current = parseHexColor(selectedHex, c.accent)
                                val (h, s, l) = rgbToHsl(current)
                                hue = h
                                sat = s
                                light = l
                            }
                            customOpen = !customOpen
                        }
                        .semantics { contentDescription = customColorLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(dotSize)
                            .clip(CircleShape)
                            .background(customBg)
                            .border(
                                width = if (isCustomSelected || customOpen) 2.dp else 1.dp,
                                color = when {
                                    isCustomSelected -> c.textPrimary
                                    customOpen -> c.accent
                                    else -> c.borderStrong
                                },
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(if (isCustomSelected) KntIcons.Edit else KntIcons.Add),
                            contentDescription = null,
                            tint = if (isCustomSelected) onAccentColor(customBg) else c.textSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = customOpen && enabled,
            enter = fadeIn(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)) +
                expandVertically(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)),
            exit = fadeOut(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)) +
                shrinkVertically(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)),
        ) {
            Surface(
                shape = RoundedCornerShape(KntRadii.rLg),
                color = c.surfaceAlt,
                border = BorderStroke(1.dp, c.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(previewColor)
                                .border(1.dp, c.borderStrong, CircleShape),
                        )
                        Text(
                            text = stringResource(Res.string.ui_custom_color),
                            color = c.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                customOpen = false
                                onSelect(colorToHex(previewColor))
                                onAfterSelect?.invoke()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = previewColor,
                                contentColor = onAccentColor(previewColor),
                            ),
                            shape = RoundedCornerShape(KntRadii.rMd),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(KntSizes.compactButton),
                        ) {
                            Text(stringResource(Res.string.ui_apply), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Hue bar
                    GradientTrackSlider(
                        value = hue / 359.5f,
                        onValueChange = { hue = (it * 359.5f).coerceIn(0f, 359.5f) },
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color(0xFFFF0000),
                                Color(0xFFFFFF00),
                                Color(0xFF00FF00),
                                Color(0xFF00FFFF),
                                Color(0xFF0000FF),
                                Color(0xFFFF00FF),
                                Color(0xFFFF0000),
                            ),
                        ),
                        thumbColor = Color.hsl(hue, 1f, 0.5f),
                        trackHeight = 18.dp,
                    )

                    // Saturation
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(stringResource(Res.string.ui_vivid), color = c.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        GradientTrackSlider(
                            value = (sat - 0.15f) / 0.85f,
                            onValueChange = { sat = (0.15f + it * 0.85f).coerceIn(0.15f, 1f) },
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color.hsl(hue, 0.15f, light),
                                    Color.hsl(hue, 1f, light),
                                ),
                            ),
                            thumbColor = previewColor,
                            trackHeight = 14.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    // Brightness
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(stringResource(Res.string.ui_tone), color = c.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        GradientTrackSlider(
                            value = (light - 0.25f) / 0.53f,
                            onValueChange = { light = (0.25f + it * 0.53f).coerceIn(0.25f, 0.78f) },
                            brush = Brush.horizontalGradient(
                                listOf(
                                    Color.hsl(hue, sat, 0.25f),
                                    Color.hsl(hue, sat, 0.52f),
                                    Color.hsl(hue, sat, 0.78f),
                                ),
                            ),
                            thumbColor = previewColor,
                            trackHeight = 14.dp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** Modal dialog for unified board accent color, custom HSL mixer, and background pattern selection. */
@Composable
fun BoardColorDialog(
    selectedHex: String?,
    selectedPreset: String,
    onSelectHex: (String?) -> Unit,
    onSelectPreset: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = KntTheme.colors
    val previewAccent = parseHexColor(selectedHex, c.accent)
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(KntRadii.rXl),
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(Res.string.ui_board_color_bg_title),
                            color = c.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(Res.string.ui_board_color_hint),
                            color = c.textMuted,
                            fontSize = 12.sp,
                        )
                    }
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(Res.string.ui_close), color = c.accentText, fontWeight = FontWeight.SemiBold)
                    }
                }
                val colorDialogScrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .kntVerticalScrollbar(colorDialogScrollState)
                        .verticalScroll(colorDialogScrollState),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AccentSwatchPicker(
                        selectedHex = selectedHex,
                        onSelect = onSelectHex,
                        allowNone = true,
                        onAfterSelect = null,
                    )
                    HorizontalDivider(color = c.border)
                    BoardBackgroundPicker(
                        selectedPreset = selectedPreset,
                        accentColor = previewAccent,
                        enabled = true,
                        onSelect = onSelectPreset,
                    )
                }
            }
        }
    }
}

@Composable
private fun GradientTrackSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    brush: Brush,
    thumbColor: Color,
    trackHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val clamped = value.coerceIn(0f, 1f)
    val thumbWidth = 16.dp
    val thumbHeight = trackHeight + 4.dp
    val touchHeight = KntSizes.touchTarget
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(touchHeight)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    onValueChange((offset.x / w).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    onValueChange((change.position.x / w).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(RoundedCornerShape(KntRadii.rPill))
                .background(brush),
        )
        val thumbWidthPx = with(LocalDensity.current) { thumbWidth.toPx() }
        val maxOffsetPx = (constraints.maxWidth - thumbWidthPx).coerceAtLeast(0f)
        val thumbOffsetPx = if (abs(maxOffsetPx) > 0f) (clamped * maxOffsetPx).roundToInt() else 0
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffsetPx.coerceAtLeast(0), 0) }
                .size(width = thumbWidth, height = thumbHeight)
                .clip(RoundedCornerShape(KntRadii.rPill))
                .background(thumbColor)
                .border(2.dp, Color.White, RoundedCornerShape(KntRadii.rPill)),
        )
    }
}
