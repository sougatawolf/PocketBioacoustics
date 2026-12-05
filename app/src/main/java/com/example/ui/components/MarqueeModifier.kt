package com.example.ui.components

import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.dp

/**
 * Shared Battery-Saver pause signal for single-line auto-scrolling marquee labels.
 * When true, marquee animations stay paused to save CPU/GPU work while dimmed.
 */
val LocalMarqueePaused = compositionLocalOf { false }

/**
 * Scrolls overflowing single-line text smoothly from right to left while leaving
 * text that already fits completely static. Pauses automatically during Battery Saver dim.
 */
fun Modifier.autoScrollMarquee(paused: Boolean? = null): Modifier = composed {
    val isPaused = paused ?: LocalMarqueePaused.current
    basicMarquee(
        iterations = if (isPaused) 0 else Int.MAX_VALUE,
        velocity = 36.dp
    )
}
