package com.bayride.app.ui.cockpit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.engine.GhostEngine
import com.bayride.app.model.CompletedSegmentEffort
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.SegmentLivePhase
import com.bayride.app.model.SegmentTimeParser
import com.bayride.app.ui.theme.BayRideColors
import java.util.Locale

/**
 * Compact dark-glass segment overlay positioned beneath [TelemetryHudView] in [RideCockpitScreen].
 * Handles Approaching (<250m), Active, and Completed phases without obscuring core cockpit controls.
 */
@Composable
fun SegmentHudOverlay(
    phase: SegmentLivePhase,
    profile: RiderProfile,
    onOpenLeaderboard: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (phase is SegmentLivePhase.Idle) return

    Box(modifier = modifier.fillMaxWidth()) {
        when (phase) {
            is SegmentLivePhase.Idle -> Unit
            is SegmentLivePhase.Approaching -> ApproachingSegmentCard(
                segment = phase.segment,
                distanceToStartMeters = phase.distanceToStartMeters,
                profile = profile
            )
            is SegmentLivePhase.Active -> ActiveSegmentCard(
                phase = phase,
                profile = profile
            )
            is SegmentLivePhase.Completed -> CompletedSegmentCard(
                effort = phase.effort,
                onOpenLeaderboard = onOpenLeaderboard
            )
        }
    }
}

@Composable
private fun ApproachingSegmentCard(
    segment: RouteSegment,
    distanceToStartMeters: Double,
    profile: RiderProfile
) {
    val shape = RoundedCornerShape(16.dp)
    val accent = BayRideColors.Orange
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.86f))
            .border(1.2.dp, accent.copy(alpha = 0.65f), shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Terrain,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(19.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "SEGMENT AHEAD",
                    color = accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.7.sp
                )
                SegmentCatBadge(label = segment.climbCategoryLabel, climbCategory = segment.climbCategory)
            }
            Text(
                text = segment.name,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildString {
                append(profile.formatDistance(segment.distanceMeters, decimals = 2))
                append(String.format(Locale.US, " • %.1f%%", segment.averageGradePercent))
                segment.prElapsedSeconds?.let {
                    append(" • PR ${RideRecord.formatDuration(it)}")
                }
                segment.komElapsedSeconds?.let {
                    append(" • KOM ${RideRecord.formatDuration(it)}")
                }
            }
            Text(
                text = meta,
                color = BayRideColors.TextSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${distanceToStartMeters.toInt().coerceAtLeast(0)}m",
                color = accent,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = "TO START",
                color = BayRideColors.TextSecondary,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun ActiveSegmentCard(
    phase: SegmentLivePhase.Active,
    profile: RiderProfile
) {
    val segment = phase.segment
    val shape = RoundedCornerShape(16.dp)
    val accent = BayRideColors.Cyan
    val prog = phase.progressFraction.toFloat().coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.88f))
            .border(1.3.dp, accent.copy(alpha = 0.65f), shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Timer,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = segment.name,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            SegmentCatBadge(label = segment.climbCategoryLabel, climbCategory = segment.climbCategory)
            Text(
                text = RideRecord.formatDuration(phase.elapsedSeconds),
                color = accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        LinearProgressIndicator(
            progress = { prog },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            color = accent,
            trackColor = Color.White.copy(alpha = 0.14f)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${formatRemainingMeters(phase.remainingMeters, profile)} left",
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                phase.ghostState?.let { gs ->
                    val aheadColor = if (gs.isAhead) BayRideColors.Green else BayRideColors.Purple
                    val deltaStr = SegmentTimeParser.formatAheadBehindDelta(gs.deltaSeconds)
                    val gapStr = GhostEngine.formatGapMeters(gs.deltaMeters)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(aheadColor.copy(alpha = 0.22f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$deltaStr ($gapStr)",
                            color = aheadColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }

                phase.estimatedFinishSeconds?.takeIf { it > 0.0 }?.let { eta ->
                    Text(
                        text = "Est ${RideRecord.formatDuration(eta)}",
                        color = BayRideColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                phase.requiredWattsToBeatGhost?.takeIf { it > 0 }?.let { reqW ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = BayRideColors.Orange,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = "${reqW}W",
                            color = BayRideColors.Orange,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompletedSegmentCard(
    effort: CompletedSegmentEffort,
    onOpenLeaderboard: (Long) -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    val accent = if (effort.isNewLocalPr || (effort.deltaVsPrSeconds ?: -1.0) >= 0.0) {
        BayRideColors.Green
    } else {
        BayRideColors.Cyan
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.90f))
            .border(1.3.dp, accent.copy(alpha = 0.72f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.20f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (effort.isNewLocalPr) Icons.Rounded.EmojiEvents else Icons.Rounded.Flag,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(19.dp)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = if (effort.isNewLocalPr) "SEGMENT COMPLETE • NEW PR!" else "SEGMENT COMPLETE",
                    color = accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp
                )
            }
            Text(
                text = effort.name,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = RideRecord.formatDuration(effort.elapsedSeconds),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                effort.deltaVsPrSeconds?.let { d ->
                    DeltaChip(label = "PR", deltaSeconds = d)
                }
                effort.deltaVsKomSeconds?.let { d ->
                    DeltaChip(label = "KOM", deltaSeconds = d)
                }
                if (effort.deltaVsPrSeconds == null && effort.deltaVsKomSeconds == null) {
                    Text(
                        text = "${effort.averagePowerWatts} W avg",
                        color = BayRideColors.TextSecondary,
                        fontSize = 11.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }

        effort.stravaSegmentId?.takeIf { it > 0L }?.let { segId ->
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(BayRideColors.Orange.copy(alpha = 0.22f))
                    .border(1.dp, BayRideColors.Orange.copy(alpha = 0.65f), CircleShape)
                    .clickable { onOpenLeaderboard(segId) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "View on Strava",
                    color = BayRideColors.Orange,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "Open Strava Leaderboard",
                    tint = BayRideColors.Orange,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@Composable
internal fun SegmentCatBadge(
    label: String,
    climbCategory: Int,
    modifier: Modifier = Modifier
) {
    val color = when (climbCategory) {
        5 -> BayRideColors.Red
        4 -> BayRideColors.Orange
        3 -> Color(0xFFFFD54F)
        2 -> BayRideColors.Cyan
        1 -> BayRideColors.Green
        else -> BayRideColors.TextSecondary
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.20f))
            .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun DeltaChip(label: String, deltaSeconds: Double) {
    val isFaster = deltaSeconds >= 0.0
    val color = if (isFaster) BayRideColors.Green else BayRideColors.Red
    Text(
        text = "$label ${SegmentTimeParser.formatDelta(deltaSeconds)}",
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        style = TextStyle(fontFeatureSettings = "tnum")
    )
}

private fun formatRemainingMeters(remainingMeters: Double, profile: RiderProfile): String {
    val clamped = remainingMeters.coerceAtLeast(0.0)
    return if (clamped < 1000.0) {
        "${clamped.toInt()}m"
    } else {
        profile.formatDistance(clamped, decimals = 2)
    }
}
