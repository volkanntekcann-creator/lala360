package com.lala360.app.design.lala

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val LalaInk = Color(0xFF16233C)
private val LalaAccent = Color(0xFF5B7FA6)

/**
 * Draws the approved A1.2 mark without changing either path, stroke width, or color.
 * All animation offsets are in the original 100 x 100 viewBox coordinate system.
 */
@Composable
fun LalaMark(
    modifier: Modifier = Modifier,
    state: LalaMotionState = LalaMotionState.BREATHE,
    settings: LalaMotionSettings = LalaMotionSettings(),
    eventKey: Long = 0L,
    contentDescription: String = "Lala360"
) {
    val motion = rememberLalaMotion(state, settings, eventKey)
    Canvas(
        modifier = modifier.semantics { this.contentDescription = contentDescription }
    ) {
        val unit = size.width / 100f
        val scaleX = size.width / 100f
        val scaleY = size.height / 100f

        val outer = Path().apply {
            moveTo(30f, 14f)
            lineTo(30f, 70f)
            lineTo(86f, 70f)
        }
        val inner = Path().apply {
            moveTo(49f, 34f)
            lineTo(49f, 54f)
            lineTo(70f, 54f)
        }

        scale(scaleX = scaleX, scaleY = scaleY, pivot = Offset.Zero) {
            translate(left = motion.outerOffset.x, top = motion.outerOffset.y) {
                scale(
                    scaleX = motion.outerScale,
                    scaleY = motion.outerScale,
                    pivot = Offset(58f, 42f)
                ) {
                    drawPath(
                        path = outer,
                        color = LalaInk,
                        style = Stroke(width = 9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
            translate(left = motion.innerOffset.x, top = motion.innerOffset.y) {
                scale(
                    scaleX = motion.innerScale,
                    scaleY = motion.innerScale,
                    pivot = Offset(59.5f, 44f)
                ) {
                    drawPath(
                        path = inner,
                        color = LalaAccent.copy(alpha = motion.innerAlpha),
                        style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
        }
    }
}
