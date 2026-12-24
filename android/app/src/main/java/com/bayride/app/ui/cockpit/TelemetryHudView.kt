package com.bayride.app.ui.cockpit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terrain
import com.bayride.app.model.TacxRoadSurfacePattern
import com.bayride.app.ui.screens.ProtocolBadgeLabel
import com.bayride.app.ui.screens.protocolBadgeColorForLabel
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.contracts.RideSessionUiState
import com.bayride.app.model.PowerZone
import com.bayride.app.model.RideControlMode
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TrailRoute
import com.bayride.app.model.WorkoutProgress
import com.bayride.app.ui.theme.BayRideColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun TelemetryHudView(
    rideState: RideSessionUiState,
    profile: RiderProfile,
    hasFtmsControl: Boolean,
    isBridgeActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    val powerZone = PowerZone.forWatts(rideState.displayedPowerWatts, profile.ftpWatts)
    val zoneColor = Color(powerZone.colorArgb)
    val gradeColor = Color(TrailRoute.gradeColorArgb(rideState.currentGradePercent))

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val isWide = maxWidth >= 700.dp

        if (isWide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                PowerPanel(
                    watts = rideState.displayedPowerWatts,
                    zone = powerZone,
                    zoneColor = zoneColor,
                    profile = profile,
                    cadenceRpm = rideState.cadenceRPM,
                    heartRateBpm = rideState.heartRateBPM
                )
                Spacer(modifier = Modifier.weight(1f))
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CenterStatsPanel(rideState = rideState, profile = profile)
                    val wp = rideState.workoutProgress
                    if (wp != null && rideState.controlMode == RideControlMode.ERG) {
                        WorkoutIntervalBanner(
                            progress = wp,
                            biasPercent = rideState.workoutBiasPercent
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                GradeAndTiltPanel(
                    rideState = rideState,
                    gradeColor = gradeColor,
                    hasFtmsControl = hasFtmsControl,
                    isBridgeActive = isBridgeActive
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    PowerPanel(
                        watts = rideState.displayedPowerWatts,
                        zone = powerZone,
                        zoneColor = zoneColor,
                        profile = profile,
                        cadenceRpm = rideState.cadenceRPM,
                        heartRateBpm = rideState.heartRateBPM,
                        compact = true
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    GradeAndTiltPanel(
                        rideState = rideState,
                        gradeColor = gradeColor,
                        hasFtmsControl = hasFtmsControl,
                        isBridgeActive = isBridgeActive,
                        compact = true
                    )
                }
                CenterStatsPanel(
                    rideState = rideState,
                    profile = profile,
                    modifier = Modifier.fillMaxWidth()
                )
                val wp = rideState.workoutProgress
                if (wp != null && rideState.controlMode == RideControlMode.ERG) {
                    WorkoutIntervalBanner(
                        progress = wp,
                        biasPercent = rideState.workoutBiasPercent
                    )
                }
            }
        }
    }
}

@Composable
private fun PowerPanel(
    watts: Int,
    zone: PowerZone,
    zoneColor: Color,
    profile: RiderProfile,
    cadenceRpm: Double,
    heartRateBpm: Int?,
    compact: Boolean = false
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .clip(shape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.78f))
            .border(1.5.dp, zoneColor.copy(alpha = 0.48f), shape)
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 9.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = "$watts",
                color = zoneColor,
                fontSize = if (compact) 40.sp else 52.sp,
                fontWeight = FontWeight.Black,
                style = TextStyle(fontFeatureSettings = "tnum"),
                lineHeight = if (compact) 40.sp else 52.sp,
                maxLines = 1
            )
            Column(
                modifier = Modifier.padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "W",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = if (compact) 12.sp else 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(zoneColor.copy(alpha = 0.28f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = zone.shortName,
                        color = zoneColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 14.dp)) {
            MiniMetric(
                icon = Icons.Rounded.Speed,
                value = profile.formatWkg(watts.toDouble()),
                unit = "W/kg",
                iconColor = Color.White.copy(alpha = 0.85f),
                compact = compact
            )
            MiniMetric(
                icon = Icons.Rounded.Loop,
                value = String.format(Locale.US, "%.0f", cadenceRpm),
                unit = "rpm",
                iconColor = BayRideColors.Cyan,
                compact = compact
            )
            MiniMetric(
                icon = Icons.Rounded.Favorite,
                value = heartRateBpm?.toString() ?: "--",
                unit = "bpm",
                iconColor = BayRideColors.Pink,
                compact = compact
            )
        }
    }
}

@Composable
private fun CenterStatsPanel(
    rideState: RideSessionUiState,
    profile: RiderProfile,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.76f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CenterStat(
            value = profile.formatSpeed(rideState.speedMPS),
            label = profile.speedUnitLabel.uppercase(Locale.US)
        )
        StatDivider()
        CenterStat(
            value = profile.formatDistance(rideState.distanceMeters, includeUnit = false, decimals = 2),
            label = profile.distanceUnitLabel.uppercase(Locale.US)
        )
        StatDivider()
        CenterStat(
            value = profile.formatElevation(rideState.elevationGainMeters, includeUnit = false),
            label = "GAIN (${profile.elevationUnitLabel.uppercase(Locale.US)})"
        )
        StatDivider()
        CenterStat(
            value = RideRecord.formatDuration(rideState.elapsedSeconds),
            label = "TIME"
        )
    }
}

@Composable
private fun WorkoutIntervalBanner(
    progress: WorkoutProgress,
    biasPercent: Double
) {
    val stepColor = Color(progress.currentStep.zone.colorArgb)
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.74f))
            .border(1.dp, stepColor.copy(alpha = 0.65f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = progress.currentStep.name.uppercase(Locale.US),
            color = stepColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "TARGET ${progress.targetWatts} W",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        progress.cadenceTargetRPM?.let { cad ->
            Text(
                text = "$cad rpm",
                color = BayRideColors.Cyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .padding(horizontal = 7.dp, vertical = 2.dp)
        ) {
            Text(
                text = RideRecord.formatDuration(progress.stepRemainingSeconds),
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        if (abs(biasPercent - 1.0) > 0.005) {
            Text(
                text = "${(biasPercent * 100.0).roundToInt()}%",
                color = Color(0xFFFFC729),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun GradeAndTiltPanel(
    rideState: RideSessionUiState,
    gradeColor: Color,
    hasFtmsControl: Boolean,
    isBridgeActive: Boolean = false,
    compact: Boolean = false
) {
    val shape = RoundedCornerShape(20.dp)
    val protocolLabel = rideState.activeProtocolBadge.ifBlank {
        when {
            rideState.usedSimulator -> "SIM"
            hasFtmsControl -> "FTMS"
            else -> "BLE"
        }
    }
    val protocolColor = protocolBadgeColorForLabel(protocolLabel)
    val showRoadFeel = rideState.activeSupportsRoadFeel &&
        rideState.activeRoadSurfacePattern != TacxRoadSurfacePattern.off
    val hasExtraBadges = rideState.leftRightBalancePercent != null ||
        rideState.smo2Percent != null ||
        rideState.drivetrainGearLabel != null ||
        isBridgeActive

    Column(
        modifier = Modifier
            .clip(shape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.78f))
            .border(1.5.dp, gradeColor.copy(alpha = 0.48f), shape)
            .padding(horizontal = if (compact) 11.dp else 14.dp, vertical = if (compact) 8.dp else 10.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BikeTiltIndicator(
                tiltPercent = if (rideState.activeSupportsTilt) rideState.commandedTiltPercent else rideState.currentGradePercent,
                color = gradeColor,
                modifier = Modifier.size(width = if (compact) 40.dp else 48.dp, height = if (compact) 28.dp else 34.dp)
            )
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = String.format(Locale.US, "%+.1f%%", rideState.currentGradePercent),
                    color = gradeColor,
                    fontSize = if (compact) 24.sp else 32.sp,
                    fontWeight = FontWeight.Black,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    lineHeight = if (compact) 26.sp else 34.sp
                )
                Text(
                    text = when {
                        rideState.controlMode == RideControlMode.ERG -> "ERG LEVEL 0%"
                        rideState.activeSupportsTilt -> String.format(Locale.US, "TILT %+.1f%%", rideState.commandedTiltPercent)
                        else -> String.format(Locale.US, "GRADE %+.1f%%", rideState.currentGradePercent)
                    },
                    color = Color.White.copy(alpha = 0.74f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }

        if (compact && (hasExtraBadges || showRoadFeel)) {
            if (showRoadFeel) {
                RoadFeelHudPill(pattern = rideState.activeRoadSurfacePattern, compact = true)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                rideState.activeRoute?.let { route ->
                    SurfaceBadgePill(route.surfaceType, compact = true)
                }
                ProtocolBadgeLabel(label = protocolLabel, color = protocolColor, compact = true)
            }
            if (hasExtraBadges) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    rideState.drivetrainGearLabel?.let { gear ->
                        GearHudPill(gear, compact = true)
                    }
                    rideState.smo2Percent?.let { smo2 ->
                        Smo2HudPill(smo2, compact = true)
                    }
                    rideState.leftRightBalancePercent?.let { bal ->
                        BalanceHudPill(bal, compact = true)
                    }
                    if (isBridgeActive) {
                        BridgeHudPill(compact = true)
                    }
                }
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showRoadFeel) {
                    RoadFeelHudPill(pattern = rideState.activeRoadSurfacePattern, compact = compact)
                }
                rideState.drivetrainGearLabel?.let { gear ->
                    GearHudPill(gear, compact = compact)
                }
                rideState.smo2Percent?.let { smo2 ->
                    Smo2HudPill(smo2, compact = compact)
                }
                rideState.leftRightBalancePercent?.let { bal ->
                    BalanceHudPill(bal, compact = compact)
                }
                rideState.activeRoute?.let { route ->
                    SurfaceBadgePill(route.surfaceType, compact = compact)
                }
                ProtocolBadgeLabel(label = protocolLabel, color = protocolColor, compact = compact)
                if (isBridgeActive) {
                    BridgeHudPill(compact = compact)
                }
            }
        }

        val pos = rideState.currentPosition
        val steepDist = pos?.upcomingSteepDistanceMeters
        if (pos != null &&
            pos.upcomingMaxGradePercent >= 5.0 &&
            steepDist != null &&
            steepDist > 25.0 &&
            rideState.controlMode == RideControlMode.SIM
        ) {
            Text(
                text = String.format(
                    Locale.US,
                    "Next steep: %.1f%% in %dm",
                    pos.upcomingMaxGradePercent,
                    steepDist.toInt()
                ),
                color = BayRideColors.Orange,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}

@Composable
private fun SurfaceBadgePill(surface: SurfaceType, compact: Boolean) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .padding(horizontal = if (compact) 6.dp else 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = surfaceIcon(surface),
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.9f),
            modifier = Modifier.size(if (compact) 9.dp else 10.dp)
        )
        Text(
            text = surface.shortName,
            color = Color.White.copy(alpha = 0.9f),
            fontSize = if (compact) 9.sp else 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun RoadFeelHudPill(pattern: TacxRoadSurfacePattern, compact: Boolean) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(BayRideColors.Orange.copy(alpha = 0.24f))
            .border(0.75.dp, BayRideColors.Orange.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = if (compact) 6.dp else 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = BayRideColors.Orange,
            modifier = Modifier.size(if (compact) 9.dp else 10.dp)
        )
        Text(
            text = "ROAD FEEL · ${pattern.shortName.uppercase(Locale.US)}",
            color = BayRideColors.Orange,
            fontSize = if (compact) 8.sp else 9.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1
        )
    }
}

@Composable
private fun BalanceHudPill(balance: Double, compact: Boolean) {
    val left = balance.roundToInt().coerceIn(0, 100)
    val right = 100 - left
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(0xFFFFD54F).copy(alpha = 0.22f))
            .padding(horizontal = if (compact) 6.dp else 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = "$left/$right",
            color = Color(0xFFFFD54F),
            fontSize = if (compact) 9.sp else 10.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1
        )
    }
}

@Composable
private fun Smo2HudPill(percent: Double, compact: Boolean) {
    val tint = Color(0xFF2EE0B8)
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.22f))
            .padding(horizontal = if (compact) 6.dp else 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = "SmO2 ${percent.roundToInt()}%",
            color = tint,
            fontSize = if (compact) 9.sp else 10.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1
        )
    }
}

@Composable
private fun GearHudPill(label: String, compact: Boolean) {
    val tint = Color(0xFFAD73FF)
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.22f))
            .padding(horizontal = if (compact) 6.dp else 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = if (compact) 9.sp else 10.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1
        )
    }
}

@Composable
private fun BridgeHudPill(compact: Boolean) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(BayRideColors.Cyan.copy(alpha = 0.24f))
            .padding(horizontal = if (compact) 5.dp else 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Sensors,
            contentDescription = null,
            tint = BayRideColors.Cyan,
            modifier = Modifier.size(if (compact) 8.dp else 9.dp)
        )
        Text(
            text = "BRIDGE",
            color = BayRideColors.Cyan,
            fontSize = if (compact) 8.sp else 9.sp,
            fontWeight = FontWeight.Black,
            maxLines = 1
        )
    }
}

private fun surfaceIcon(surface: SurfaceType): ImageVector = when (surface) {
    SurfaceType.pavedSmooth -> Icons.AutoMirrored.Rounded.DirectionsBike
    SurfaceType.pavedRough -> Icons.Rounded.Route
    SurfaceType.gravel -> Icons.Rounded.Terrain
    SurfaceType.dirt -> Icons.Rounded.Landscape
}

@Composable
private fun MiniMetric(
    icon: ImageVector,
    value: String,
    unit: String,
    iconColor: Color,
    compact: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(if (compact) 11.dp else 13.dp)
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = if (compact) 11.sp else 13.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        if (!compact) {
            Text(
                text = unit,
                color = BayRideColors.TextSecondary,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun CenterStat(
    value: String,
    label: String
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1
        )
        Text(
            text = label,
            color = BayRideColors.TextSecondary,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun StatDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(26.dp)
            .background(Color.White.copy(alpha = 0.15f))
    )
}
