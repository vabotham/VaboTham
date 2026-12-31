package com.vabotham.shared.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.core.BoardBackgroundPreset
import com.vabotham.shared.resources.*
import com.vabotham.shared.ui.theme.KntIcons
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.contrastRatio
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Returns the subtle background tint stops driven directly by the board's brand/accent color. */
private fun patternTintBrush(
    preset: BoardBackgroundPreset,
    boardAccent: Color,
    dark: Boolean,
    isPreview: Boolean = false,
): Brush {
    val boost = if (isPreview) 1.35f else 1f
    return when (preset) {
        BoardBackgroundPreset.Default,
        BoardBackgroundPreset.DotGrid,
        BoardBackgroundPreset.Grid,
        BoardBackgroundPreset.Crosshatch,
        BoardBackgroundPreset.Diagonal,
        BoardBackgroundPreset.Waves -> {
            val topAlpha = (if (dark) 0.16f else 0.11f) * boost
            val midAlpha = (if (dark) 0.05f else 0.03f) * boost
            Brush.verticalGradient(
                0f to boardAccent.copy(alpha = topAlpha.coerceAtMost(0.32f)),
                0.42f to boardAccent.copy(alpha = midAlpha.coerceAtMost(0.14f)),
                0.85f to Color.Transparent,
            )
        }
        BoardBackgroundPreset.SoftGlow -> {
            val c1 = (if (dark) 0.24f else 0.15f) * boost
            val c2 = (if (dark) 0.10f else 0.06f) * boost
            val c3 = (if (dark) 0.04f else 0.02f) * boost
            Brush.linearGradient(
                listOf(
                    boardAccent.copy(alpha = c1.coerceAtMost(0.38f)),
                    boardAccent.copy(alpha = c2.coerceAtMost(0.18f)),
                    boardAccent.copy(alpha = c3.coerceAtMost(0.08f)),
                ),
            )
        }
    }
}

private fun DrawScope.drawPatternOverlay(
    preset: BoardBackgroundPreset,
    inkColor: Color,
    stepPx: Float,
    dotRadiusPx: Float,
    strokeWidthPx: Float,
) {
    if (stepPx <= 0f || size.width <= 0f || size.height <= 0f) return
    when (preset) {
        BoardBackgroundPreset.Default, BoardBackgroundPreset.SoftGlow -> Unit
        BoardBackgroundPreset.DotGrid -> {
            var y = stepPx / 2f
            while (y < size.height) {
                var x = stepPx / 2f
                while (x < size.width) {
                    drawCircle(color = inkColor, radius = dotRadiusPx, center = Offset(x, y))
                    x += stepPx
                }
                y += stepPx
            }
        }
        BoardBackgroundPreset.Grid -> {
            var x = stepPx / 2f
            while (x < size.width) {
                drawLine(color = inkColor, start = Offset(x, 0f), end = Offset(x, size.height), strokeWidth = strokeWidthPx)
                x += stepPx
            }
            var y = stepPx / 2f
            while (y < size.height) {
                drawLine(color = inkColor, start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = strokeWidthPx)
                y += stepPx
            }
        }
        BoardBackgroundPreset.Crosshatch -> {
            val h = size.height
            var startX = -h
            while (startX < size.width + h) {
                drawLine(
                    color = inkColor,
                    start = Offset(startX, h),
                    end = Offset(startX + h, 0f),
                    strokeWidth = strokeWidthPx,
                )
                drawLine(
                    color = inkColor,
                    start = Offset(startX, 0f),
                    end = Offset(startX + h, h),
                    strokeWidth = strokeWidthPx,
                )
                startX += stepPx
            }
        }
        BoardBackgroundPreset.Diagonal -> {
            val h = size.height
            var startX = -h
            while (startX < size.width + h) {
                drawLine(
                    color = inkColor,
                    start = Offset(startX, h),
                    end = Offset(startX + h, 0f),
                    strokeWidth = strokeWidthPx,
                )
                startX += stepPx
            }
        }
        BoardBackgroundPreset.Waves -> {
            val halfWave = (stepPx * 1.35f).coerceAtLeast(1f)
            val amplitude = stepPx * 0.28f
            val path = Path()
            var y = stepPx * 0.5f
            while (y < size.height + stepPx) {
                path.moveTo(0f, y)
                var x = 0f
                var up = true
                while (x < size.width + halfWave) {
                    val midX = x + halfWave * 0.5f
                    val nextX = x + halfWave
                    val ctrlY = if (up) y - amplitude else y + amplitude
                    path.quadraticTo(midX, ctrlY, nextX, y)
                    x = nextX
                    up = !up
                }
                y += stepPx
            }
            drawPath(path = path, color = inkColor, style = Stroke(width = strokeWidthPx))
        }
    }
}

private fun BoardBackgroundPreset.hasOverlay(): Boolean =
    this != BoardBackgroundPreset.Default && this != BoardBackgroundPreset.SoftGlow

/** Fixed-to-viewport subtle board background canvas. Lanes & cards keep solid surfaces for WCAG 4.5:1. */
@Composable
fun BoardBackgroundLayer(
    presetId: String?,
    boardAccent: Color,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    val preset = BoardBackgroundPreset.fromId(presetId)
    val tintBrush = patternTintBrush(preset, boardAccent, c.dark)
    val patternInk = if (c.dark) {
        boardAccent.copy(alpha = 0.14f)
    } else {
        boardAccent.copy(alpha = 0.13f)
    }

    Box(modifier = modifier.fillMaxSize().background(c.bg)) {
        Box(modifier = Modifier.fillMaxSize().background(tintBrush))
        if (preset.hasOverlay()) {
            Canvas(modifier = Modifier.fillMaxSize().clipToBounds()) {
                val step = when (preset) {
                    BoardBackgroundPreset.DotGrid -> 22.dp.toPx()
                    BoardBackgroundPreset.Grid -> 26.dp.toPx()
                    BoardBackgroundPreset.Crosshatch -> 24.dp.toPx()
                    BoardBackgroundPreset.Diagonal -> 20.dp.toPx()
                    BoardBackgroundPreset.Waves -> 24.dp.toPx()
                    BoardBackgroundPreset.Default, BoardBackgroundPreset.SoftGlow -> 22.dp.toPx()
                }
                val ink = if (preset == BoardBackgroundPreset.Crosshatch) {
                    patternInk.copy(alpha = patternInk.alpha * 0.8f)
                } else {
                    patternInk
                }
                drawPatternOverlay(
                    preset = preset,
                    inkColor = ink,
                    stepPx = step,
                    dotRadiusPx = 1.35.dp.toPx(),
                    strokeWidthPx = 1.dp.toPx(),
                )
            }
        }
    }
}

@Composable
private fun patternLabel(preset: BoardBackgroundPreset): String = when (preset) {
    BoardBackgroundPreset.Default -> stringResource(Res.string.bg_preset_default)
    BoardBackgroundPreset.DotGrid -> stringResource(Res.string.bg_preset_dot_grid)
    BoardBackgroundPreset.Grid -> stringResource(Res.string.bg_preset_grid)
    BoardBackgroundPreset.Crosshatch -> stringResource(Res.string.bg_preset_crosshatch)
    BoardBackgroundPreset.Diagonal -> stringResource(Res.string.bg_preset_diagonal)
    BoardBackgroundPreset.Waves -> stringResource(Res.string.bg_preset_waves)
    BoardBackgroundPreset.SoftGlow -> stringResource(Res.string.bg_preset_soft_glow)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoardBackgroundPicker(
    selectedPreset: String,
    accentColor: Color,
    enabled: Boolean = true,
    onSelect: (String) -> Unit,
) {
    val c = KntTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(Res.string.bg_preset_label),
            color = c.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BoardBackgroundPreset.entries.forEach { preset ->
                val selected = BoardBackgroundPreset.fromId(selectedPreset) == preset
                val previewTint = patternTintBrush(preset, accentColor, c.dark, isPreview = true)
                val previewInk = if (c.dark) accentColor.copy(alpha = 0.28f) else accentColor.copy(alpha = 0.30f)
                val checkTint = if (contrastRatio(Color.White, accentColor) >= contrastRatio(Color(0xFF111827), accentColor)) {
                    Color.White
                } else {
                    Color(0xFF111827)
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .width(74.dp)
                        .clip(RoundedCornerShape(KntRadii.rMd))
                        .selectable(
                            selected = selected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelect(preset.id) },
                        )
                        .padding(vertical = 2.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rMd),
                        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) accentColor else c.border),
                        modifier = Modifier.fillMaxWidth().height(38.dp),
                    ) {
                        Box(modifier = Modifier.fillMaxSize().background(c.bg)) {
                            Box(modifier = Modifier.fillMaxSize().background(previewTint))
                            if (preset.hasOverlay()) {
                                Canvas(modifier = Modifier.fillMaxSize().clipToBounds()) {
                                    drawPatternOverlay(
                                        preset = preset,
                                        inkColor = if (preset == BoardBackgroundPreset.Crosshatch) {
                                            previewInk.copy(alpha = previewInk.alpha * 0.8f)
                                        } else {
                                            previewInk
                                        },
                                        stepPx = 10.dp.toPx(),
                                        dotRadiusPx = 1.dp.toPx(),
                                        strokeWidthPx = 1.dp.toPx(),
                                    )
                                }
                            }
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(3.dp)
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(accentColor),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(KntIcons.Check),
                                        contentDescription = null,
                                        tint = checkTint,
                                        modifier = Modifier.size(10.dp),
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = patternLabel(preset),
                        color = if (selected) c.textPrimary else c.textMuted,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
