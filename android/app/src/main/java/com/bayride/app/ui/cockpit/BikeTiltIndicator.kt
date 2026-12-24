package com.bayride.app.ui.cockpit

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.min

/**
 * Animated side-profile diamond-frame bicycle pitching smoothly between -15% and +20%
 * in lockstep with the trainer tilt actuator.
 */
@Composable
fun BikeTiltIndicator(
    tiltPercent: Double,
    color: Color,
    modifier: Modifier = Modifier
) {
    val clampedTilt = tiltPercent.coerceIn(-15.0, 20.0)
    val targetPitchDegrees = (-atan(clampedTilt / 100.0) * 180.0 / PI * 1.6).toFloat()
    val animatedPitch by animateFloatAsState(
        targetValue = targetPitchDegrees,
        animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
        label = "bike_tilt_pitch"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // Subtle horizon reference line
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .offset(y = 11.dp)
                .background(Color.White.copy(alpha = 0.22f))
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = animatedPitch
                }
        ) {
            val w = size.width
            val h = size.height
            val rearCenter = Offset(w * 0.24f, h * 0.68f)
            val frontCenter = Offset(w * 0.76f, h * 0.68f)
            val wheelR = min(w, h) * 0.24f
            val bb = Offset(w * 0.46f, h * 0.68f)
            val seatTop = Offset(w * 0.37f, h * 0.33f)
            val headTop = Offset(w * 0.69f, h * 0.31f)

            val wheelStroke = Stroke(width = 2.1.dp.toPx())
            drawCircle(
                color = Color.White.copy(alpha = 0.90f),
                radius = wheelR,
                center = rearCenter,
                style = wheelStroke
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.90f),
                radius = wheelR,
                center = frontCenter,
                style = wheelStroke
            )

            // Diamond frame
            val framePath = Path().apply {
                moveTo(rearCenter.x, rearCenter.y)
                lineTo(bb.x, bb.y)
                lineTo(seatTop.x, seatTop.y)
                close()
                moveTo(seatTop.x, seatTop.y)
                lineTo(headTop.x, headTop.y)
                lineTo(bb.x, bb.y)
                moveTo(headTop.x, headTop.y)
                lineTo(frontCenter.x, frontCenter.y)
            }
            drawPath(
                path = framePath,
                color = color,
                style = Stroke(
                    width = 2.3.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )

            // Saddle & drops
            val cockpitPath = Path().apply {
                moveTo(seatTop.x - 4.5.dp.toPx(), seatTop.y - 2.dp.toPx())
                lineTo(seatTop.x + 4.5.dp.toPx(), seatTop.y - 2.dp.toPx())
                moveTo(headTop.x, headTop.y)
                lineTo(headTop.x + 5.5.dp.toPx(), headTop.y - 2.dp.toPx())
            }
            drawPath(
                path = cockpitPath,
                color = Color.White,
                style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}
