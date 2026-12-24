package com.bayride.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import com.bayride.app.bluetooth.BikeSimulator
import com.bayride.app.model.SensorSlot
import kotlin.math.roundToInt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.engine.GhostEngine
import com.bayride.app.model.GhostSelection
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.StravaSegmentEffortsResult
import com.bayride.app.model.StructuredWorkout
import com.bayride.app.model.TrailRoute
import com.bayride.app.model.WorkoutLibrary
import com.bayride.app.ui.cockpit.SegmentCatBadge
import com.bayride.app.ui.components.ElevationSparklineCanvas
import com.bayride.app.ui.theme.BayRideColors
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteLaunchSheet(
    route: TrailRoute,
    deps: BayRideUiDependencies,
    initialWorkout: StructuredWorkout? = null,
    initialSegments: List<RouteSegment> = emptyList(),
    onDismiss: () -> Unit
) {
    val profile by deps.profile.collectAsStateWithLifecycle()
    val bluetooth by deps.bluetooth.state.collectAsStateWithLifecycle()
    val eco by deps.bleEcosystem.collectAsStateWithLifecycle()
    val bridge by deps.bridgeState.collectAsStateWithLifecycle()
    val simulator by deps.simulator.state.collectAsStateWithLifecycle()
    val activePresetId by deps.activeSimulatorPresetId.collectAsStateWithLifecycle()
    val strava by deps.stravaService.state.collectAsStateWithLifecycle()
    val history by deps.historyStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val activePreset = remember(activePresetId) {
        BikeSimulator.presets.firstOrNull { it.id == activePresetId } ?: BikeSimulator.presets.first()
    }
    val hasPower = eco.hasAnyPowerSource || bluetooth.bikeState.isConnected
    val usingSim = simulator.isEnabled || !hasPower
    val activeSupportsTilt = if (usingSim) activePreset.supportsTilt else eco.supportsPhysicalTilt
    var exportError by remember(route.id) { mutableStateOf<String?>(null) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedWorkout by remember(route.id, initialWorkout?.id) {
        mutableStateOf(initialWorkout)
    }
    var segments by remember(route.id, initialSegments) {
        val base = deps.segmentsForRoute(route)
        val merged = (base + initialSegments).distinctBy { it.stravaSegmentId ?: it.id }
        mutableStateOf(merged)
    }
    var ghostSelection by remember(route.id) { mutableStateOf<GhostSelection>(GhostSelection.Off) }
    var isLoadingGhost by remember(route.id) { mutableStateOf(false) }
    var stravaEffortMessage by remember(route.id) { mutableStateOf<String?>(null) }
    var starringSegmentId by remember { mutableStateOf<Long?>(null) }
    val bins = remember(route.id, route.points.size) { resampleRouteBins(route, 80) }
    val localBestGhost = remember(history.rides, route.id) {
        GhostEngine.bestLocalGhost(history.rides, route)
    }
    val primarySegment = remember(segments) {
        segments.maxByOrNull { it.climbCategory * 10000.0 + it.distanceMeters }
    }

    LaunchedEffect(route.id) {
        if (hasPower && !bluetooth.isScanning) {
            deps.simulator.setEnabled(false)
        }
    }

    LaunchedEffect(route.id, strava.isConnected, strava.needsScopeUpgrade) {
        if (!strava.isConnected || strava.needsScopeUpgrade) return@LaunchedEffect
        val idsToFetch = segments.mapNotNull { it.stravaSegmentId }.distinct().take(6)
        for (segId in idsToFetch) {
            deps.stravaService.fetchSegmentDetail(segId).onSuccess { detail ->
                segments = segments.map { seg ->
                    if (seg.stravaSegmentId == segId) seg.withDetail(detail) else seg
                }
            }
        }
    }

    suspend fun resolveGhostAndLaunch() {
        val workoutToStart = selectedWorkout
        val currentSegments = segments
        var resolvedGhost: GhostTrack? = null
        stravaEffortMessage = null

        when (val sel = ghostSelection) {
            is GhostSelection.Off -> Unit
            is GhostSelection.LocalBest -> resolvedGhost = localBestGhost
            is GhostSelection.Imported -> resolvedGhost = sel.track
            is GhostSelection.CustomTargetTime -> {
                resolvedGhost = GhostEngine.physicsTargetTime(
                    route = route,
                    targetElapsedSeconds = sel.targetSeconds,
                    profile = profile,
                    name = sel.label
                )
            }
            is GhostSelection.CustomTargetWkg -> {
                resolvedGhost = GhostEngine.physicsTargetWkg(
                    route = route,
                    targetWkg = sel.targetWkg,
                    profile = profile,
                    name = sel.label
                )
            }
            is GhostSelection.KomPacer -> {
                val seg = primarySegment
                val komSec = seg?.komElapsedSeconds
                resolvedGhost = if (seg != null && komSec != null && komSec > 10.0) {
                    GhostEngine.physicsTargetTime(
                        route = route,
                        targetElapsedSeconds = komSec,
                        profile = profile,
                        name = "KOM • ${seg.name}",
                        startDistanceMeters = seg.startDistanceMeters,
                        endDistanceMeters = seg.endDistanceMeters,
                        segment = seg
                    )
                } else {
                    GhostEngine.physicsTargetWkg(
                        route = route,
                        targetWkg = 5.2,
                        profile = profile,
                        name = "KOM Pacer (Est. 5.2 W/kg)"
                    )
                }
            }
            is GhostSelection.QomPacer -> {
                val seg = primarySegment
                val qomSec = seg?.qomElapsedSeconds
                resolvedGhost = if (seg != null && qomSec != null && qomSec > 10.0) {
                    GhostEngine.physicsTargetTime(
                        route = route,
                        targetElapsedSeconds = qomSec,
                        profile = profile,
                        name = "QOM • ${seg.name}",
                        startDistanceMeters = seg.startDistanceMeters,
                        endDistanceMeters = seg.endDistanceMeters,
                        segment = seg
                    )
                } else {
                    GhostEngine.physicsTargetWkg(
                        route = route,
                        targetWkg = 4.3,
                        profile = profile,
                        name = "QOM Pacer (Est. 4.3 W/kg)"
                    )
                }
            }
            is GhostSelection.MyStravaPR, is GhostSelection.LastStravaEffort -> {
                val seg = primarySegment
                val segId = seg?.stravaSegmentId
                if (seg != null && segId != null) {
                    isLoadingGhost = true
                    val effortResult = deps.stravaService.fetchSegmentEfforts(segId)
                    when (val res = effortResult.getOrNull()) {
                        is StravaSegmentEffortsResult.Success -> {
                            val targetEffort = if (sel is GhostSelection.MyStravaPR) {
                                res.efforts.minByOrNull { it.elapsedTime }
                            } else {
                                res.efforts.maxByOrNull { it.startDate ?: "" }
                            }
                            if (targetEffort != null) {
                                val label = if (sel is GhostSelection.MyStravaPR) {
                                    "My PR • ${seg.name}"
                                } else {
                                    "Last Effort • ${seg.name}"
                                }
                                resolvedGhost = deps.stravaService.fetchEffortStreams(
                                    effortId = targetEffort.id,
                                    segmentId = segId,
                                    segmentName = seg.name,
                                    routeId = route.id,
                                    routeStartOffsetMeters = seg.startDistanceMeters,
                                    label = label
                                ).getOrNull()
                            }
                        }
                        is StravaSegmentEffortsResult.SubscriptionRequired -> {
                            stravaEffortMessage = res.message
                        }
                        null -> Unit
                    }
                    if (resolvedGhost == null && seg.prElapsedSeconds != null) {
                        resolvedGhost = GhostEngine.physicsTargetTime(
                            route = route,
                            targetElapsedSeconds = seg.prElapsedSeconds,
                            profile = profile,
                            name = "PR Pace • ${seg.name}",
                            startDistanceMeters = seg.startDistanceMeters,
                            endDistanceMeters = seg.endDistanceMeters,
                            segment = seg
                        )
                    }
                    isLoadingGhost = false
                }
            }
            is GhostSelection.SegmentEffort -> {
                val seg = currentSegments.firstOrNull { it.stravaSegmentId == sel.segmentId }
                isLoadingGhost = true
                resolvedGhost = deps.stravaService.fetchEffortStreams(
                    effortId = sel.effortId,
                    segmentId = sel.segmentId,
                    segmentName = seg?.name ?: sel.label,
                    routeId = route.id,
                    routeStartOffsetMeters = seg?.startDistanceMeters ?: 0.0,
                    label = sel.label
                ).getOrNull()
                isLoadingGhost = false
            }
        }

        onDismiss()
        deps.launchRideWithGhost(route, workoutToStart, resolvedGhost, currentSegments)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BayRideColors.SheetBg,
        contentColor = BayRideColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // Inline header bar matching iOS modal navigation title
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.CenterStart)
                ) {
                    Text(
                        text = "Cancel",
                        color = BayRideColors.Cyan,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "Ride Setup",
                    color = BayRideColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Header summary
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = route.region.uppercase(Locale.US),
                            color = BayRideColors.Cyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(BayRideColors.Green.copy(alpha = 0.22f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = route.elevationSource ?: route.elevationBadge,
                                color = BayRideColors.Green,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Text(
                        text = route.name,
                        color = BayRideColors.TextPrimary,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = route.description,
                        color = BayRideColors.TextSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                }

                // Key route metrics
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LaunchMetricBox(
                        title = "DISTANCE",
                        value = profile.formatDistance(route.totalDistanceMeters, decimals = 1),
                        modifier = Modifier.weight(1f)
                    )
                    LaunchMetricBox(
                        title = "GAIN",
                        value = profile.formatElevation(route.totalElevationGainMeters),
                        modifier = Modifier.weight(1f)
                    )
                    LaunchMetricBox(
                        title = "MAX GRADE",
                        value = String.format(Locale.US, "%.1f%%", route.maxGradePercent),
                        modifier = Modifier.weight(1f)
                    )
                }

                // Elevation preview
                ElevationSparklineCanvas(
                    bins = bins,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .clip(RoundedCornerShape(14.dp))
                )

                // Hardware & Mode card (dynamic protocol badge, preset name, sensor chips)
                val primaryDevice = eco.connectedDevices[SensorSlot.controllableTrainer]
                    ?: eco.connectedDevices[SensorSlot.powerMeter]
                val hwTitle = if (usingSim) {
                    "Simulator: ${activePreset.name}"
                } else {
                    primaryDevice?.name ?: bluetooth.connectedBikeName ?: eco.powerSourceLabel
                }
                val protoLabel = if (usingSim) {
                    "SIM"
                } else {
                    eco.activeProtocolBadge.ifBlank { if (bluetooth.hasFtmsControl) "FTMS" else "BLE" }
                }
                val hwSubtitle = when {
                    usingSim && activePreset.supportsTilt ->
                        "Simulating power, cadence, HR & tilt (${activePreset.minGradePercent.roundToInt()}% to +${activePreset.maxGradePercent.roundToInt()}%)"
                    usingSim ->
                        "Simulating ${activePreset.manufacturer} ${activePreset.model} telemetry"
                    eco.supportsPhysicalTilt ->
                        "Live tilt (${eco.activeMinGradePercent.roundToInt()}% to +${eco.activeMaxGradePercent.roundToInt()}%) & road resistance active"
                    eco.powerSourceLabel.contains("virtual", ignoreCase = true) ->
                        "Classic trainer Virtual Power from wheel speed sensor"
                    eco.connectedDevices.containsKey(SensorSlot.controllableTrainer) ->
                        "Live controllable trainer resistance & telemetry active"
                    else ->
                        "Live power sensor telemetry active"
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.06f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "HARDWARE & MODE",
                                color = BayRideColors.TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                            ProtocolBadgeLabel(label = protoLabel, compact = true)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (hasPower && !simulator.isEnabled) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.AutoAwesome
                                },
                                contentDescription = null,
                                tint = if (hasPower && !simulator.isEnabled) {
                                    BayRideColors.Green
                                } else {
                                    BayRideColors.Cyan
                                },
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = hwTitle,
                                    color = BayRideColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = hwSubtitle,
                                    color = BayRideColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            Switch(
                                checked = simulator.isEnabled,
                                onCheckedChange = { deps.simulator.setEnabled(it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.Black,
                                    checkedTrackColor = BayRideColors.Cyan
                                )
                            )
                        }

                        // Connected sensor chips
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (hasPower) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(BayRideColors.Green.copy(alpha = 0.16f))
                                        .padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = eco.powerSourceLabel,
                                        color = BayRideColors.Green,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            val hr = bluetooth.heartRateBPM
                            if (hr != null || eco.connectedDevices.containsKey(SensorSlot.heartRateMonitor) || bluetooth.hrmState.isConnected) {
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(BayRideColors.Pink.copy(alpha = 0.18f))
                                        .padding(horizontal = 7.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Favorite,
                                        contentDescription = null,
                                        tint = BayRideColors.Pink,
                                        modifier = Modifier.size(10.dp)
                                    )
                                    Text(
                                        text = hr?.let { "$it bpm" } ?: "HRM Ready",
                                        color = BayRideColors.Pink,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            if (bridge.isEnabled && bridge.isActive) {
                                ProtocolBadgeLabel(label = "BRIDGE", color = BayRideColors.Cyan, compact = true)
                            }
                        }

                        if (hasPower && simulator.isEnabled) {
                            Text(
                                text = "Tip: Turn Sim off to ride directly with your connected sensors.",
                                color = BayRideColors.Orange,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Segments on This Route card
                SegmentsOnRouteCard(
                    segments = segments,
                    profile = profile,
                    isStravaConnected = strava.isConnected,
                    isStravaSubscriber = strava.isSubscriber,
                    needsScopeUpgrade = strava.needsScopeUpgrade,
                    starringSegmentId = starringSegmentId,
                    onToggleStar = { seg ->
                        val segId = seg.stravaSegmentId ?: return@SegmentsOnRouteCard
                        scope.launch {
                            starringSegmentId = segId
                            deps.stravaService.setSegmentStarred(segId, !seg.starred)
                                .onSuccess { detail ->
                                    segments = segments.map { s ->
                                        if (s.stravaSegmentId == segId) s.withDetail(detail) else s
                                    }
                                }
                            starringSegmentId = null
                        }
                    },
                    onOpenLeaderboard = { segId -> deps.openStravaLeaderboard(segId) },
                    onConnectStrava = {
                        onDismiss()
                        deps.setSelectedTab(3)
                    },
                    onUpgradeScope = { deps.launchStravaOAuth() }
                )

                // Ghost Racer Picker
                GhostPickerSection(
                    selection = ghostSelection,
                    onSelectionChange = {
                        ghostSelection = it
                        stravaEffortMessage = null
                    },
                    profile = profile,
                    primarySegment = primarySegment,
                    localBestGhost = localBestGhost,
                    isStravaConnected = strava.isConnected,
                    isStravaSubscriber = strava.isSubscriber,
                    stravaEffortMessage = stravaEffortMessage,
                    isLoadingGhost = isLoadingGhost,
                    onImportGhostStream = deps.importGhostStream
                )

                // Export .FIT Course for Bike Computer
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            deps.exportFitCourse(route).onFailure { err ->
                                exportError = err.message ?: "Unable to export .FIT course."
                            }
                        },
                    shape = RoundedCornerShape(14.dp),
                    color = BayRideColors.Orange.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, BayRideColors.Orange.copy(alpha = 0.28f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = null,
                            tint = BayRideColors.Orange,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Export .FIT Course (Bike Computer)",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Send to Garmin Edge, Wahoo ELEMNT, Hammerhead Karoo & more",
                                color = BayRideColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                exportError?.let { err ->
                    Text(
                        text = err,
                        color = BayRideColors.Red,
                        fontSize = 11.sp
                    )
                }

                // Ride mode selector
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "RIDE TYPE",
                        color = BayRideColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )

                    ModeOptionRow(
                        title = "Free Ride (SIM Mode)",
                        subtitle = if (activeSupportsTilt) {
                            "Trainer tilt & resistance follow real road gradient & ${route.surfaceType.displayName} rolling resistance"
                        } else {
                            "Resistance & speed physics follow real road gradient & ${route.surfaceType.displayName} surface"
                        },
                        icon = Icons.Rounded.Terrain,
                        color = BayRideColors.Cyan,
                        isSelected = selectedWorkout == null,
                        onClick = { selectedWorkout = null }
                    )

                    WorkoutLibrary.builtInWorkouts.forEach { workout ->
                        ModeOptionRow(
                            title = workout.name,
                            subtitle = "${workout.formattedDuration} • ~${workout.estimatedTSS(profile.ftpWatts)} TSS • ERG Mode",
                            icon = Icons.Rounded.Bolt,
                            color = BayRideColors.Orange,
                            isSelected = selectedWorkout?.id == workout.id,
                            onClick = { selectedWorkout = workout }
                        )
                    }
                }

                // Start CTA
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color(0xFF00D4FF), Color(0xFF008FFF))
                            )
                        )
                        .clickable(enabled = !isLoadingGhost) {
                            scope.launch { resolveGhostAndLaunch() }
                        }
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isLoadingGhost) {
                            CircularProgressIndicator(
                                color = Color.Black,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Text(
                            text = when {
                                isLoadingGhost -> "Preparing Ghost…"
                                selectedWorkout != null -> "Start ERG Workout"
                                ghostSelection !is GhostSelection.Off -> "Start Race vs Ghost"
                                else -> "Start Free Ride"
                            },
                            color = Color.Black,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LaunchMetricBox(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.06f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                color = BayRideColors.TextSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = value,
                color = BayRideColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ModeOptionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    color: Color,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) BayRideColors.Cyan.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f),
        border = BorderStroke(
            width = 1.dp,
            color = if (isSelected) BayRideColors.Cyan else Color.White.copy(alpha = 0.08f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(color.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(19.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    color = BayRideColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = BayRideColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isSelected) BayRideColors.Cyan else BayRideColors.TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun SegmentsOnRouteCard(
    segments: List<RouteSegment>,
    profile: com.bayride.app.model.RiderProfile,
    isStravaConnected: Boolean,
    isStravaSubscriber: Boolean,
    needsScopeUpgrade: Boolean,
    starringSegmentId: Long?,
    onToggleStar: (RouteSegment) -> Unit,
    onOpenLeaderboard: (Long) -> Unit,
    onConnectStrava: () -> Unit,
    onUpgradeScope: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SEGMENTS ON THIS ROUTE (${segments.size})",
                    color = BayRideColors.TextSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                if (!isStravaConnected) {
                    Text(
                        text = "Connect Strava",
                        color = BayRideColors.Orange,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(onClick = onConnectStrava)
                    )
                } else if (needsScopeUpgrade) {
                    Text(
                        text = "Upgrade Scope",
                        color = BayRideColors.Orange,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(onClick = onUpgradeScope)
                    )
                }
            }

            if (isStravaConnected && !needsScopeUpgrade && !isStravaSubscriber) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = BayRideColors.Cyan.copy(alpha = 0.09f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Strava Subscriber-only effort streams unavailable — PR/KOM physics pacers still work.",
                        color = BayRideColors.TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(9.dp)
                    )
                }
            }

            if (segments.isEmpty()) {
                Text(
                    text = if (isStravaConnected) {
                        "No bundled or starred segments overlap this route yet."
                    } else {
                        "Connect Strava in Settings to sync starred segments, PRs, and KOM/QOM benchmarks."
                    },
                    color = BayRideColors.TextSecondary,
                    fontSize = 12.sp
                )
            } else {
                segments.forEach { seg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.28f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(11.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = seg.name,
                                    color = BayRideColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                SegmentCatBadge(
                                    label = seg.climbCategoryLabel,
                                    climbCategory = seg.climbCategory
                                )
                                if (isStravaConnected && seg.stravaSegmentId != null) {
                                    if (starringSegmentId == seg.stravaSegmentId) {
                                        CircularProgressIndicator(
                                            color = BayRideColors.Orange,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        IconButton(
                                            onClick = { onToggleStar(seg) },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (seg.starred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                                contentDescription = if (seg.starred) "Unstar segment" else "Star segment",
                                                tint = if (seg.starred) BayRideColors.Orange else BayRideColors.TextSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            val statsLine = buildString {
                                append(profile.formatDistance(seg.distanceMeters, decimals = 2))
                                append(String.format(Locale.US, " • %.1f%% avg", seg.averageGradePercent))
                                append(" • ${profile.formatElevation(seg.elevationGainMeters)}")
                            }
                            Text(
                                text = statsLine,
                                color = BayRideColors.TextSecondary,
                                fontSize = 11.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    seg.prElapsedSeconds?.let { pr ->
                                        Text(
                                            text = "PR ${RideRecord.formatDuration(pr)}",
                                            color = BayRideColors.Green,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                    }
                                    val komText = seg.komDisplay?.takeIf { it.isNotBlank() }
                                        ?: seg.komElapsedSeconds?.let(RideRecord::formatDuration)
                                    komText?.let { kom ->
                                        Text(
                                            text = "KOM $kom",
                                            color = BayRideColors.Purple,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                    }
                                    val qomText = seg.qomDisplay?.takeIf { it.isNotBlank() }
                                        ?: seg.qomElapsedSeconds?.let(RideRecord::formatDuration)
                                    qomText?.let { qom ->
                                        Text(
                                            text = "QOM $qom",
                                            color = BayRideColors.Pink,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                    }
                                    seg.effortCount?.let { count ->
                                        Text(
                                            text = "$count efforts",
                                            color = BayRideColors.TextSecondary,
                                            fontSize = 10.sp
                                        )
                                    }
                                }

                                seg.stravaSegmentId?.takeIf { it > 0L }?.let { segId ->
                                    Row(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(BayRideColors.Orange.copy(alpha = 0.18f))
                                            .clickable { onOpenLeaderboard(segId) }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = "Leaderboard",
                                            color = BayRideColors.Orange,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = "Open Strava leaderboard",
                                            tint = BayRideColors.Orange,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
