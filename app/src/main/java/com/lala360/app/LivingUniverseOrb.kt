package com.lala360.app

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/** Semantic states for the isolated Living Universe ORB prototype. */
internal enum class LivingUniverseOrbState(val accessibilityLabel: String) {
    IDLE("Lala hazır"),
    LISTENING("Lala dinliyor"),
    THINKING("Lala düşünüyor"),
    REMINDING("Lala hatırlatıyor"),
    WARNING("Lala uyarıyor")
}

/** Maps only observable chat activity to a truthful ORB state. */
internal fun resolveLivingUniverseOrbState(
    isListening: Boolean,
    isSending: Boolean
): LivingUniverseOrbState = when {
    isListening -> LivingUniverseOrbState.LISTENING
    isSending -> LivingUniverseOrbState.THINKING
    else -> LivingUniverseOrbState.IDLE
}

/** Maps Android's system animator setting to the ORB's reduced-motion mode. */
internal fun resolveSystemReduceMotion(areAnimatorsEnabled: Boolean): Boolean = !areAnimatorsEnabled

/**
 * A lightweight, Canvas-based ORB prototype.
 *
 * This component is intentionally standalone: callers must pass a real state.
 * It does not start microphone, reminder, warning, or network operations.
 */
@Composable
internal fun LivingUniverseOrb(
    state: LivingUniverseOrbState = LivingUniverseOrbState.IDLE,
    modifier: Modifier = Modifier,
    diameter: Dp = 112.dp,
    reduceMotion: Boolean = false
) {
    if (reduceMotion) {
        LivingUniverseOrbCanvas(
            state = state,
            modifier = modifier,
            diameter = diameter,
            motion = 0f,
            reduceMotion = true
        )
    } else {
        val transition = rememberInfiniteTransition(label = "living-universe-orb")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 3600),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb-breath"
        )
        LivingUniverseOrbCanvas(
            state = state,
            modifier = modifier,
            diameter = diameter,
            motion = phase,
            reduceMotion = false
        )
    }
}

@Composable
private fun LivingUniverseOrbCanvas(
    state: LivingUniverseOrbState,
    modifier: Modifier,
    diameter: Dp,
    motion: Float,
    reduceMotion: Boolean
) {
    val accent = state.accentColor()

    Canvas(
        modifier = modifier
            .size(diameter)
            .semantics { contentDescription = state.accessibilityLabel }
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.34f
        val pulse = 1f + motion * 0.035f
        val outerRadius = radius * 1.55f * pulse

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.25f), accent.copy(alpha = 0.07f), Color.Transparent),
                center = center,
                radius = outerRadius * 1.55f
            ),
            radius = outerRadius * 1.55f,
            center = center
        )
        drawCircle(
            color = accent.copy(alpha = 0.24f),
            radius = outerRadius,
            center = center,
            style = Stroke(width = size.minDimension * 0.012f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFB8EFFF), Color(0xFF5269C8), Color(0xFF171A3A)),
                center = Offset(center.x - radius * 0.28f, center.y - radius * 0.32f),
                radius = radius * 1.65f
            ),
            radius = radius * pulse,
            center = center
        )
        val orbitRadius = radius * 1.22f
        val angle = (motion * 2f * PI.toFloat()) - PI.toFloat() / 2f
        val orbitPoint = Offset(
            center.x + sin(angle) * orbitRadius,
            center.y + kotlin.math.cos(angle) * orbitRadius
        )
        drawCircle(
            color = Color(0xFFD9F8FF).copy(alpha = if (reduceMotion) 0.8f else 0.55f + motion * 0.35f),
            radius = size.minDimension * 0.025f,
            center = orbitPoint
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.75f),
            radius = radius * 0.12f,
            center = Offset(center.x - radius * 0.25f, center.y - radius * 0.28f)
        )
    }
}

private fun LivingUniverseOrbState.accentColor(): Color = when (this) {
    LivingUniverseOrbState.IDLE -> Color(0xFFA7ADBD)
    LivingUniverseOrbState.LISTENING -> Color(0xFF75D7E8)
    LivingUniverseOrbState.THINKING -> Color(0xFFA99BFF)
    LivingUniverseOrbState.REMINDING -> Color(0xFFFFC078)
    LivingUniverseOrbState.WARNING -> Color(0xFFFF737D)
}
