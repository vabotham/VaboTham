package com.vabotham.shared.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** VaboTham Concept 1 (Folded Ribbon V-Check) matching assets/brand/vabotham_icon_rounded.svg. */
@Composable
fun KntBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.width / 512f
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF6366F1), Color(0xFF4F46E5)),
                start = Offset.Zero,
                end = Offset(this.size.width, this.size.height),
            ),
            topLeft = Offset.Zero,
            size = Size(this.size.width, this.size.height),
            cornerRadius = CornerRadius(112f * s, 112f * s),
        )
        val rightArm = Path().apply {
            moveTo(240.25f * s, 327.11f * s)
            lineTo(336.0f * s, 116f * s)
            lineTo(402.0f * s, 116f * s)
            quadraticTo(414f * s, 116f * s, 409.63f * s, 132.92f * s)
            lineTo(293.90f * s, 390.10f * s)
            quadraticTo(290f * s, 396f * s, 284.78f * s, 396f * s)
            lineTo(271.25f * s, 396f * s)
            close()
        }
        val foldSeam = Path().apply {
            moveTo(240.25f * s, 327.11f * s)
            lineTo(250.25f * s, 304.89f * s)
            lineTo(291.25f * s, 396.00f * s)
            lineTo(271.25f * s, 396.00f * s)
            close()
        }
        val leftArm = Path().apply {
            moveTo(102.37f * s, 202.92f * s)
            quadraticTo(98f * s, 186f * s, 113.31f * s, 186f * s)
            lineTo(168.99f * s, 186f * s)
            quadraticTo(176f * s, 186f * s, 179.93f * s, 193.08f * s)
            lineTo(271.25f * s, 396f * s)
            lineTo(197.01f * s, 396f * s)
            quadraticTo(190f * s, 396f * s, 186.07f * s, 388.92f * s)
            close()
        }
        drawPath(rightArm, Color.White)
        drawPath(foldSeam, Color(0xFFC7D2FE))
        drawPath(leftArm, Color.White)
    }
}
