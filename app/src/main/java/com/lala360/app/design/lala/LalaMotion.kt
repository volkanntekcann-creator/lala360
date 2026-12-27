package com.lala360.app.design.lala

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.coroutineScope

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
    val transition = rememberInfiniteTransition(label = "lala-a12-motion")
    val breathe by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2300, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lala-breathe"
    )
    val listenPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2100, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lala-listen"
    )
    val thinkPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "lala-think"
    )

    val eventProgress = remember { Animatable(0f) }
    LaunchedEffect(state, eventKey, settings.shouldAnimate) {
        eventProgress.snapTo(0f)
        if (settings.shouldAnimate && (state == LalaMotionState.REMIND || state == LalaMotionState.WARN)) {
            eventProgress.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = if (state == LalaMotionState.REMIND) 1700 else 1450
                    0f at 0
                    1f at 260
                    0f at 520
                    1f at 780
                    0f at durationMillis
                }
            )
        }
    }

    if (!settings.shouldAnimate) return LalaMotionValues()

    return when (state) {
        LalaMotionState.BREATHE -> LalaMotionValues(
            outerScale = 1f + 0.0175f * breathe,
            innerScale = 1f + 0.03f * breathe,
            innerAlpha = 0.94f + 0.06f * breathe
        )
        LalaMotionState.LISTEN -> LalaMotionValues(
            outerOffset = Offset(0.5f * listenPhase, -0.25f * listenPhase),
            innerOffset = Offset(-3.5f * listenPhase, 2.5f * listenPhase),
            innerScale = 1f + 0.012f * listenPhase
        )
        LalaMotionState.THINK -> {
            val step = when {
                thinkPhase < 0.34f -> Offset(2.5f, -1.5f)
                thinkPhase < 0.67f -> Offset(4f, 1f)
                else -> Offset(1.5f, 3f)
            }
            LalaMotionValues(
                outerScale = 1f + 0.008f * breathe,
                innerOffset = step
            )
        }
        LalaMotionState.REMIND -> LalaMotionValues(
            innerOffset = Offset(0f, -3.5f * eventProgress.value),
            innerScale = 1f + 0.035f * eventProgress.value
        )
        LalaMotionState.WARN -> LalaMotionValues(
            outerScale = 1f + 0.012f * eventProgress.value,
            innerOffset = Offset(3.5f * eventProgress.value, -3.5f * eventProgress.value),
            innerScale = 1f + 0.07f * eventProgress.value
        )
    }
}
