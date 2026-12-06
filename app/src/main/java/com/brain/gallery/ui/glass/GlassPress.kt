package com.brain.gallery.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/**
 * The press language of the glass: a quiet 3% scale-in under the finger and a
 * no-bounce spring back on release.
 *
 * It complements the bounded ripple rather than replacing it, and it lives in
 * graphicsLayer only, so a pressed card never relayouts. Pair it with the same
 * [MutableInteractionSource] you hand to `clickable`/`combinedClickable`.
 */
@Composable
fun Modifier.glassPress(
    source: MutableInteractionSource,
    pressedScale: Float = 0.97f
): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(stiffness = 900f, dampingRatio = 1f),
        label = "glassPress"
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
