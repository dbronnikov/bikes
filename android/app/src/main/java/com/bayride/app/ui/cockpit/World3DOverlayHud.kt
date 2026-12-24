package com.bayride.app.ui.cockpit

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TurnSlightLeft
import androidx.compose.material.icons.rounded.TurnSlightRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material.icons.rounded.UTurnRight
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.engine.RouteEngine
import com.bayride.app.model.RoutePosition
import com.bayride.app.model.TrailRoute
import com.bayride.app.model.TurnDirection
import com.bayride.app.model.UpcomingTurnSummary
import com.bayride.app.ui.theme.BayRideColors
import com.bayride.app.world3d.World3DSessionController
import com.bayride.app.world3d.World3DSurface
import com.bayride.app.world3d.WorldAtmosphere
import com.bayride.app.world3d.WorldBiome
import java.util.Locale

/**
 * Upcoming turn / hairpin & steep-ramp callout pills placed cleanly underneath [TelemetryHudView].
 */
@Composable
fun WorldCalloutPillsRow(
    route: TrailRoute,
    position: RoutePosition,
    nearbyLandmarkName: String? = null,
    showPacer: Boolean = false,
    pacerGapMeters: Double = 0.0,
    isWorldPrimary: Boolean = true,
    modifier: Modifier = Modifier
) {
    val upcomingTurn = remember(route.id, (position.distanceMeters / 10.0).toInt()) {
        RouteEngine.upcomingTurn(
            route = route,
            distanceMeters = position.distanceMeters,
            lookaheadMeters = 190.0
        )
    }

    val steepDist = position.upcomingSteepDistanceMeters
    val showSteepWarning = position.upcomingMaxGradePercent >= 7.5 &&
        steepDist != null && steepDist in 20.0..180.0
    val showLandmark = isWorldPrimary && !nearbyLandmarkName.isNullOrBlank()
    val showPacerGap = isWorldPrimary && showPacer

    if (upcomingTurn == null && !showSteepWarning && !showLandmark && !showPacerGap) return

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (upcomingTurn != null || showSteepWarning) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (upcomingTurn != null) {
                    WorldTurnPill(turn = upcomingTurn)
                }
                if (showSteepWarning) {
                    WorldSteepPill(
                        maxGradePercent = position.upcomingMaxGradePercent,
                        distanceMeters = steepDist
                    )
                }
            }
        }
        if (showLandmark || showPacerGap) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showLandmark) {
                    LandmarkBadgePill(name = nearbyLandmarkName)
                }
                if (showPacerGap) {
                    PacerGapPill(gapMeters = pacerGapMeters)
                }
            }
        }
    }
}

@Composable
private fun LandmarkBadgePill(name: String) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.80f))
            .border(1.dp, Color(0xFFFFD54F).copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Explore,
            contentDescription = null,
            tint = Color(0xFFFFD54F),
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = name,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun PacerGapPill(gapMeters: Double) {
    val rounded = kotlin.math.round(gapMeters).toInt()
    val text = if (rounded >= 0) "PACER +${rounded}m" else "PACER ${rounded}m"
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.66f))
            .border(1.dp, BayRideColors.Cyan.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.DirectionsBike,
            contentDescription = null,
            tint = BayRideColors.Cyan,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = text,
            color = BayRideColors.Cyan,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1
        )
    }
}

/**
 * Compact status chip showing active 3D biome/atmosphere or MapLibre terrain attribution.
 */
@Composable
fun WorldModeBadge(
    isWorldPrimary: Boolean,
    biome: WorldBiome,
    atmosphere: WorldAtmosphere,
    modifier: Modifier = Modifier
) {
    val label = if (isWorldPrimary) {
        val biomeLabel = when (biome) {
            WorldBiome.coastalHeadlands -> "Coastal Headlands"
            WorldBiome.redwoodCanyon -> "Redwood Canyon"
            WorldBiome.urbanSkyline -> "SF Skyline"
            WorldBiome.mountainSummit -> "Mountain Summit"
            WorldBiome.reservoirTrail -> "Reservoir Trail"
        }
        "3D World • $biomeLabel • ${atmosphere.label} • USGS 3DEP DEM"
    } else {
        "3D Map • © OpenStreetMap / OpenFreeMap • AWS Terrain"
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0A0F1C).copy(alpha = 0.76f))
            .border(0.8.dp, BayRideColors.Cyan.copy(alpha = 0.32f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (isWorldPrimary) Icons.Rounded.Landscape else Icons.Rounded.Map,
            contentDescription = null,
            tint = BayRideColors.Cyan,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.90f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2
        )
    }
}

/**
 * Floating Picture-in-Picture heading-up Mini-Map shown in 3D World mode; tap to swap to 3D Map.
 */
@Composable
fun MiniMapPiPCard(
    headingDegrees: Double,
    gradePercent: Double,
    onSwapToPrimary: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    mapContent: @Composable () -> Unit
) {
    var isExpanded by remember { mutableStateOf(false) }

    val cardWidth by animateDpAsState(
        targetValue = if (isExpanded) 292.dp else 188.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "minimap_pip_width"
    )
    val cardHeight by animateDpAsState(
        targetValue = if (isExpanded) 182.dp else 122.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "minimap_pip_height"
    )

    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .width(cardWidth)
            .shadow(14.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .border(1.2.dp, BayRideColors.Cyan.copy(alpha = 0.45f), shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.86f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Map,
                contentDescription = null,
                tint = BayRideColors.Cyan,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = "3D MINI-MAP",
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp
            )
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(BayRideColors.Cyan)
                    .clickable(onClick = onSwapToPrimary)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "Swap",
                    color = Color.Black,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (isExpanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                contentDescription = if (isExpanded) "Collapse mini-map" else "Expand mini-map",
                tint = Color.White.copy(alpha = 0.82f),
                modifier = Modifier
                    .size(14.dp)
                    .clickable { isExpanded = !isExpanded }
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Hide mini-map",
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier
                    .size(14.dp)
                    .clickable(onClick = onClose)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .background(Color(0xFF0A0F1C))
        ) {
            mapContent()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onSwapToPrimary)
            )
            CompassGradeChip(
                headingDegrees = headingDegrees,
                gradePercent = gradePercent,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
            )
        }
    }
}

/**
 * Floating Picture-in-Picture live 3D World card shown when cockpit is in 3D Map mode;
 * tapping swaps back to fullscreen 3D World mode.
 */
@Composable
fun World3DPiPCard(
    controller: World3DSessionController,
    headingDegrees: Double,
    gradePercent: Double,
    onSwapToPrimary: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isExpanded by remember { mutableStateOf(false) }

    val cardWidth by animateDpAsState(
        targetValue = if (isExpanded) 316.dp else 210.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "world_pip_width"
    )
    val cardHeight by animateDpAsState(
        targetValue = if (isExpanded) 196.dp else 132.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "world_pip_height"
    )

    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .width(cardWidth)
            .shadow(14.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .border(1.2.dp, BayRideColors.Cyan.copy(alpha = 0.45f), shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.86f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Landscape,
                contentDescription = null,
                tint = BayRideColors.Cyan,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = "3D ROAD VIEW",
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.6.sp
            )
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(BayRideColors.Cyan)
                    .clickable(onClick = onSwapToPrimary)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "Swap",
                    color = Color.Black,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (isExpanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                contentDescription = if (isExpanded) "Collapse 3D road view" else "Expand 3D road view",
                tint = Color.White.copy(alpha = 0.82f),
                modifier = Modifier
                    .size(14.dp)
                    .clickable { isExpanded = !isExpanded }
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Hide 3D road view",
                tint = Color.White.copy(alpha = 0.72f),
                modifier = Modifier
                    .size(14.dp)
                    .clickable(onClick = onClose)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .background(Color(0xFF0A0F1C))
        ) {
            World3DSurface(
                controller = controller,
                interactiveLook = false,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(onClick = onSwapToPrimary)
            )
            CompassGradeChip(
                headingDegrees = headingDegrees,
                gradePercent = gradePercent,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
            )
        }
    }
}

@Composable
private fun CompassGradeChip(
    headingDegrees: Double,
    gradePercent: Double,
    modifier: Modifier = Modifier
) {
    val norm = ((headingDegrees % 360.0) + 360.0) % 360.0
    val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val compass = dirs[((norm + 22.5) / 45.0).toInt() % 8]
    val gradeColor = Color(TrailRoute.gradeColorArgb(gradePercent))
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.72f))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = String.format(Locale.US, "%s %.0f°", compass, norm),
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        Text(
            text = String.format(Locale.US, "%+.1f%%", gradePercent),
            color = gradeColor,
            fontSize = 9.sp,
            fontWeight = FontWeight.ExtraBold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
private fun WorldTurnPill(turn: UpcomingTurnSummary) {
    val isHairpin = turn.direction == TurnDirection.HAIRPIN_LEFT || turn.direction == TurnDirection.HAIRPIN_RIGHT
    val accent = if (isHairpin) BayRideColors.Orange else BayRideColors.Cyan
    val icon = when (turn.direction) {
        TurnDirection.SLIGHT_LEFT -> Icons.Rounded.TurnSlightLeft
        TurnDirection.LEFT -> Icons.Rounded.TurnLeft
        TurnDirection.SHARP_LEFT -> Icons.Rounded.TurnSharpLeft
        TurnDirection.HAIRPIN_LEFT -> Icons.Rounded.UTurnLeft
        TurnDirection.SLIGHT_RIGHT -> Icons.Rounded.TurnSlightRight
        TurnDirection.RIGHT -> Icons.Rounded.TurnRight
        TurnDirection.SHARP_RIGHT -> Icons.Rounded.TurnSharpRight
        TurnDirection.HAIRPIN_RIGHT -> Icons.Rounded.UTurnRight
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.84f))
            .border(1.2.dp, accent.copy(alpha = 0.65f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = turn.direction.shortLabel,
            tint = accent,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = "${turn.direction.shortLabel} • ${turn.distanceMeters.toInt()}m",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
private fun WorldSteepPill(maxGradePercent: Double, distanceMeters: Double) {
    val gradeColor = Color(TrailRoute.gradeColorArgb(maxGradePercent))
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.84f))
            .border(1.2.dp, gradeColor.copy(alpha = 0.65f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Warning,
            contentDescription = null,
            tint = gradeColor,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = String.format(Locale.US, "%.1f%% in %dm", maxGradePercent, distanceMeters.toInt()),
            color = gradeColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}
