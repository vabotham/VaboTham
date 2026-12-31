package com.vabotham.shared.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.onAccentColor

@Composable
fun BadgeDot(
    text: String,
    bg: Color,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val minSize = if (compact) 14.dp else 18.dp
    val hPad = if (compact) 3.dp else 5.dp
    val vPad = if (compact) 0.5.dp else 1.dp
    val fontSize = if (compact) 8.5.sp else 10.sp
    val lineHeight = if (compact) 11.sp else 13.sp
    Box(
        modifier = modifier
            .heightIn(min = minSize)
            .widthIn(min = minSize)
            .clip(RoundedCornerShape(KntRadii.rSm))
            .background(bg)
            .padding(horizontal = hPad, vertical = vPad),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = onAccentColor(bg),
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}
