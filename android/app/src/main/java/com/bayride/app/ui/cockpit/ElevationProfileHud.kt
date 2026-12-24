package com.bayride.app.ui.cockpit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.model.ElevationBin
import com.bayride.app.model.GhostLiveState
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.StructuredWorkout
import com.bayride.app.model.TrailRoute
import com.bayride.app.model.WorkoutProgress
import com.bayride.app.ui.components.WorkoutProgressBarCanvas
import com.bayride.app.ui.theme.BayRideColors
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun ElevationProfileHud(
    bins: List<ElevationBin>,
    progressFraction: Double,
    remainingText: String,
    workout: StructuredWorkout?,
    workoutProgress: WorkoutProgress?,
    segments: List<RouteSegment> = emptyList(),
    routeTotalDistanceMeters: Double = 0.0,
    activeSegmentId: String? = null,
    ghostState: GhostLiveState? = null,
    modifier: Modifier = Modifier
) {
    val profileShape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (workout != null && workoutProgress != null) {
            WorkoutProgressBarCanvas(
                workout = workout,
                elapsedSeconds = workoutProgress.totalElapsedSeconds,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .clip(RoundedCornerShape(6.dp))
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(profileShape)
                .border(1.dp, Color.White.copy(alpha = 0.12f), profileShape)
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawRect(
                    color = Color.Black.copy(alpha = 0.42f),
                    size = Size(size.width, size.height)
                )
                if (bins.size < 2) return@Canvas

                val minE = bins.minOf { it.elevationMeters }
                val maxE = bins.maxOf { it.elevationMeters }
                val spanE = max(15.0, maxE - minE)
                val topPad = 10.dp.toPx()
                val bottomPad = 4.dp.toPx()
                val usableH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                fun pt(i: Int): Offset {
                    val x = bins[i].fraction.toFloat().coerceIn(0f, 1f) * size.width
                    val norm = ((bins[i].elevationMeters - minE) / spanE).toFloat()
                    val y = size.height - bottomPad - norm * usableH
                    return Offset(x, y)
                }

                val fullPath = Path().apply {
                    moveTo(0f, size.height)
                    for (i in bins.indices) {
                        val p = pt(i)
                        lineTo(p.x, p.y)
                    }
                    lineTo(size.width, size.height)
                    close()
                }

                // Remaining translucent fill
                drawPath(path = fullPath, color = Color.White.copy(alpha = 0.14f))

                // Segment span highlights (emphasizes active/approaching segment like iOS)
                if (segments.isNotEmpty() && routeTotalDistanceMeters > 1.0) {
                    for (seg in segments) {
                        val sFrac = (seg.startDistanceMeters / routeTotalDistanceMeters).toFloat().coerceIn(0f, 1f)
                        val eFrac = (seg.endDistanceMeters / routeTotalDistanceMeters).toFloat().coerceIn(sFrac, 1f)
                        val sX = sFrac * size.width
                        val eX = eFrac * size.width
                        val spanW = max(2f, eX - sX)
                        val isActive = seg.id == activeSegmentId
                        drawRect(
                            color = BayRideColors.Orange.copy(alpha = if (isActive) 0.28f else 0.11f),
                            topLeft = Offset(sX, 0f),
                            size = Size(spanW, size.height)
                        )
                        if (isActive) {
                            drawRect(
                                color = BayRideColors.Orange,
                                topLeft = Offset(sX, 0f),
                                size = Size(spanW, 2.5.dp.toPx())
                            )
                        }
                    }
                }

                // Clipped cyan completed portion
                val progX = progressFraction.toFloat().coerceIn(0f, 1f) * size.width
                clipRect(left = 0f, top = 0f, right = progX, bottom = size.height) {
                    drawPath(
                        path = fullPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                BayRideColors.Cyan.copy(alpha = 0.45f),
                                BayRideColors.Cyan.copy(alpha = 0.12f)
                            ),
                            startY = 0f,
                            endY = size.height
                        )
                    )
                }

                // Grade-colored crest stroke
                val crestWidth = 2.5.dp.toPx()
                for (i in 0 until bins.size - 1) {
                    drawLine(
                        color = Color(TrailRoute.gradeColorArgb(bins[i].gradePercent)),
                        start = pt(i),
                        end = pt(i + 1),
                        strokeWidth = crestWidth,
                        cap = StrokeCap.Round
                    )
                }

                // Vertical dashed rider guide & marker dot
                val idx = (progressFraction * (bins.size - 1))
                    .roundToInt()
                    .coerceIn(0, bins.size - 1)
                val riderPt = pt(idx)

                drawLine(
                    color = Color.White.copy(alpha = 0.35f),
                    start = Offset(riderPt.x, 0f),
                    end = Offset(riderPt.x, size.height),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                )

                drawCircle(
                    color = Color.White,
                    radius = 5.5.dp.toPx(),
                    center = riderPt
                )
                drawCircle(
                    color = BayRideColors.Cyan,
                    radius = 3.5.dp.toPx(),
                    center = riderPt
                )

                // Ghost vertical marker & dot
                ghostState?.let { gs ->
                    val ghostIdx = (gs.ghostProgressFraction * (bins.size - 1))
                        .roundToInt()
                        .coerceIn(0, bins.size - 1)
                    val ghostPt = pt(ghostIdx)

                    drawLine(
                        color = BayRideColors.Purple.copy(alpha = 0.78f),
                        start = Offset(ghostPt.x, 0f),
                        end = Offset(ghostPt.x, size.height),
                        strokeWidth = 1.4.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()), 0f)
                    )
                    drawCircle(
                        color = BayRideColors.Orange,
                        radius = 6.dp.toPx(),
                        center = ghostPt
                    )
                    drawCircle(
                        color = BayRideColors.Purple,
                        radius = 4.dp.toPx(),
                        center = ghostPt
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = remainingText,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}
