package com.lala360.app.design.lala

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset

/**
 * Motion values are expressed in the mark's 100 x 100 design coordinate space.
 * They are converted to pixels only at draw time, so movement scales with the icon.
 */
internal data class LalaMotionValues(
    val outerOffset: Offset = Offset.Zero,
    val outerScale: Float = 1f,
    val innerOffset: Offset = Offset.Zero,
    val innerScale: Float = 1f,
    val innerAlpha: Float = 1f
)

@Composable
internal fun rememberLalaMotion(
    state: LalaMotionState,
    settings: LalaMotionSettings,
    eventKey: Long
): LalaMotionValues {
    if (!settings.shouldAnimate) return LalaMotionValues()

    return when (state) {
        LalaMotionState.BREATHE -> breatheMotion()
        LalaMotionState.LISTEN -> listenMotion()
        LalaMotionState.THINK -> thinkMotion()
        LalaMotionState.REMIND -> eventMotion(state, eventKey)
        LalaMotionState.WARN -> eventMotion(state, eventKey)
    }
}

/** Only the selected continuous state owns an active infinite transition. */
@Composable
private fun breatheMotion(): LalaMotionValues {
    val transition = rememberInfiniteTransition(label = "lala-breathe-transition")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2300, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lala-breathe"
    )
    return LalaMotionValues(
        outerScale = 1f + 0.0175f * phase,
        innerScale = 1f + 0.03f * phase,
        innerAlpha = 0.94f + 0.06f * phase
    )
}

@Composable
private fun listenMotion(): LalaMotionValues {
    val transition = rememberInfiniteTransition(label = "lala-listen-transition")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2100, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lala-listen"
    )
    return LalaMotionValues(
        outerOffset = Offset(0.5f * phase, -0.25f * phase),
        innerOffset = Offset(-3.5f * phase, 2.5f * phase),
        innerScale = 1f + 0.012f * phase
    )
}

@Composable
private fun thinkMotion(): LalaMotionValues {
    val transition = rememberInfiniteTransition(label = "lala-think-transition")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "lala-think"
    )
    val step = when {
        phase < 0.34f -> Offset(2.5f, -1.5f)
        phase < 0.67f -> Offset(4f, 1f)
        else -> Offset(1.5f, 3f)
    }
    return LalaMotionValues(
        outerScale = 1.008f,
        innerOffset = step
    )
}

/**
 * Event states play twice and return to rest. Change [eventKey] for a new event
 * while the semantic state remains unchanged.
 */
@Composable
private fun eventMotion(state: LalaMotionState, eventKey: Long): LalaMotionValues {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(state, eventKey) {
        progress.snapTo(0f)
        val duration = if (state == LalaMotionState.REMIND) 1700 else 1450
        progress.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = duration
                0f at 0
                1f at 260
                0f at 520
                1f at 780
                0f at duration
            }
        )
    }
    return if (state == LalaMotionState.REMIND) {
        LalaMotionValues(
            innerOffset = Offset(0f, -3.5f * progress.value),
            innerScale = 1f + 0.035f * progress.value
        )
    } else {
        LalaMotionValues(
            outerScale = 1f + 0.012f * progress.value,
            innerOffset = Offset(3.5f * progress.value, -3.5f * progress.value),
            innerScale = 1f + 0.07f * progress.value
        )
    }
}
