package com.vabotham.shared.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.vabotham.shared.ui.theme.KntMotion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal data class TaskArrivalFeedback(
    val cardId: String,
    val token: Int,
    val completed: Boolean,
)

internal data class TaskArrivalVisual(
    val alpha: Float,
    val offsetPx: Float,
    val checkScale: Float,
    val checkAlpha: Float,
)

/** Subtle arrival fade/slide for a moved task and check scale/fade when it lands in Done. */
@Composable
internal fun rememberTaskArrivalVisual(
    token: Int,
    completed: Boolean,
    reducedMotion: Boolean,
    onFinished: () -> Unit = {},
): TaskArrivalVisual {
    val finished by rememberUpdatedState(onFinished)
    val startOffsetPx = with(LocalDensity.current) { 10.dp.toPx() }
    val animate = token > 0 && !reducedMotion
    val alpha = remember(token, reducedMotion) { Animatable(if (animate) 0.55f else 1f) }
    val offset = remember(token, reducedMotion) { Animatable(if (animate) startOffsetPx else 0f) }
    val checkScale = remember(token, completed, reducedMotion) {
        Animatable(if (animate && completed) 0.55f else 1f)
    }
    val checkAlpha = remember(token, completed, reducedMotion) {
        Animatable(if (animate && completed) 0f else 1f)
    }
    LaunchedEffect(token, completed, reducedMotion) {
        if (token <= 0) return@LaunchedEffect
        if (!animate) {
            alpha.snapTo(1f)
            offset.snapTo(0f)
            checkScale.snapTo(1f)
            checkAlpha.snapTo(1f)
            finished()
            return@LaunchedEffect
        }
        val spec = KntMotion.tweenSpec<Float>(KntMotion.quickMs)
        coroutineScope {
            launch { alpha.animateTo(1f, spec) }
            launch { offset.animateTo(0f, spec) }
            if (completed) {
                launch { checkScale.animateTo(1f, spec) }
                launch { checkAlpha.animateTo(1f, spec) }
            }
        }
        finished()
    }
    return TaskArrivalVisual(
        alpha = alpha.value,
        offsetPx = offset.value,
        checkScale = checkScale.value,
        checkAlpha = checkAlpha.value,
    )
}
