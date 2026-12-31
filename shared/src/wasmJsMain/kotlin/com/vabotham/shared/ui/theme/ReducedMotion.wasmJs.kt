@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.shared.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

private fun jsPrefersReducedMotion(): Boolean =
    js("Boolean(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches)")

private fun jsWatchReducedMotion(onChange: (Boolean) -> Unit): () -> Unit =
    js(
        """(function (onChange) {
            var mq = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)');
            if (!mq) return function () {};
            var handler = function (event) { onChange(Boolean(event.matches)); };
            if (mq.addEventListener) mq.addEventListener('change', handler);
            else if (mq.addListener) mq.addListener(handler);
            return function () {
                if (mq.removeEventListener) mq.removeEventListener('change', handler);
                else if (mq.removeListener) mq.removeListener(handler);
            };
        })(onChange)""",
    )

@Composable
actual fun platformReducedMotion(): Boolean {
    var reduced by remember { mutableStateOf(runCatching { jsPrefersReducedMotion() }.getOrDefault(false)) }
    DisposableEffect(Unit) {
        val cleanup = runCatching { jsWatchReducedMotion { reduced = it } }.getOrNull()
        onDispose { cleanup?.invoke() }
    }
    return reduced
}
