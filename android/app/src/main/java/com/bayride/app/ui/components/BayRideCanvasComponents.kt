package com.bayride.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.bayride.app.model.ElevationBin
import com.bayride.app.model.StructuredWorkout
import com.bayride.app.model.TrailRoute
import com.bayride.app.ui.theme.BayRideColors
import kotlin.math.max

@Composable
fun ElevationSparklineCanvas(
    bins: List<ElevationBin>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        drawRect(
            color = Color.Black.copy(alpha = 0.35f),
            size = Size(size.width, size.height)
        )
        if (bins.size < 2) return@Canvas

        val minE = bins.minOf { it.elevationMeters }
        val maxE = bins.maxOf { it.elevationMeters }
        val spanE = max(15.0, maxE - minE)
        val topPad = 8f
        val bottomPad = 4f
        val usableH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

        fun point(i: Int): Offset {
            val x = bins[i].fraction.toFloat().coerceIn(0f, 1f) * size.width
            val norm = ((bins[i].elevationMeters - minE) / spanE).toFloat()
            val y = size.height - bottomPad - norm * usableH
            return Offset(x, y)
        }

        val fillPath = Path().apply {
            moveTo(0f, size.height)
            for (i in bins.indices) {
                val p = point(i)
                lineTo(p.x, p.y)
            }
            lineTo(size.width, size.height)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    BayRideColors.Cyan.copy(alpha = 0.32f),
                    BayRideColors.Cyan.copy(alpha = 0.04f)
                ),
                startY = 0f,
                endY = size.height
            )
        )

        val strokeWidth = (2.5f * density).coerceAtLeast(2.5f)
        for (i in 0 until bins.size - 1) {
            val p0 = point(i)
            val p1 = point(i + 1)
            drawLine(
                color = Color(TrailRoute.gradeColorArgb(bins[i].gradePercent)),
                start = p0,
                end = p1,
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun WorkoutProgressBarCanvas(
    workout: StructuredWorkout,
    elapsedSeconds: Double,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        drawRect(
            color = Color.Black.copy(alpha = 0.45f),
            size = Size(size.width, size.height)
        )
        val total = max(1.0, workout.totalDurationSeconds.toDouble())
        val maxPct = max(1.15, workout.maxFTPPercent)

        var cursor = 0.0
        for (step in workout.steps) {
            val dur = step.durationSeconds.toDouble()
            val x0 = (cursor / total).toFloat() * size.width
            val x1 = ((cursor + dur) / total).toFloat() * size.width
            val h0 = (step.startFTPPercent / maxPct).toFloat() * (size.height - 2f)
            val h1 = (step.endFTPPercent / maxPct).toFloat() * (size.height - 2f)

            val block = Path().apply {
                moveTo(x0, size.height)
                lineTo(x0, size.height - h0)
                lineTo(x1, size.height - h1)
                lineTo(x1, size.height)
                close()
            }

            val isPast = (cursor + dur) <= elapsedSeconds
            val baseColor = Color(step.zone.colorArgb)
            drawPath(
                path = block,
                color = baseColor.copy(alpha = if (isPast) 0.35f else 0.85f)
            )
            cursor += dur
        }

        val px = (elapsedSeconds / total).toFloat().coerceIn(0f, 1f) * size.width
        drawLine(
            color = Color.White,
            start = Offset(px, 0f),
            end = Offset(px, size.height),
            strokeWidth = (2f * density).coerceAtLeast(2f),
            cap = StrokeCap.Butt
        )
    }
}
