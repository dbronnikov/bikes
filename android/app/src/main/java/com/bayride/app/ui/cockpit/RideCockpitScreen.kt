package com.bayride.app.ui.cockpit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.contracts.RideSessionUiState
import com.bayride.app.model.RideControlMode
import com.bayride.app.model.RideLifecycleState
import com.bayride.app.model.SegmentLivePhase
import com.bayride.app.ui.theme.BayRideColors
import com.bayride.app.world3d.CockpitViewMode
import com.bayride.app.world3d.World3DSurface
import com.bayride.app.world3d.WorldAtmosphere
import com.bayride.app.world3d.WorldCameraPreset

@Composable
fun RideCockpitScreen(deps: BayRideUiDependencies) {
    val profile by deps.profile.collectAsState()
    val rideState by deps.rideController.state.collectAsState()
    val btState by deps.bluetooth.state.collectAsState()
    val bridgeSnapshot by deps.bridgeState.collectAsState()
    val simState by deps.simulator.state.collectAsState()
    val worldBiome by deps.world3DController.activeBiome.collectAsState()
    val routeDefaultAtmosphere by deps.world3DController.defaultAtmosphere.collectAsState()
    val nearbyLandmarkName by deps.world3DController.nearbyLandmarkName.collectAsState()
    val pacerGapMeters by deps.world3DController.pacerGapMeters.collectAsState()

    var cockpitMode by remember {
        mutableStateOf(deps.demoCockpitMode ?: profile.preferredCockpitMode)
    }
    var worldCamera by remember {
        mutableStateOf(deps.demoWorldCamera ?: profile.preferredWorldCamera)
    }
    var atmosphereOverride by remember {
        mutableStateOf<WorldAtmosphere?>(deps.demoAtmosphere ?: profile.preferredAtmosphere)
    }
    var showPiP by remember {
        mutableStateOf(deps.demoShowPiP ?: profile.showMiniMapPiP)
    }
    var showPacer by remember {
        mutableStateOf(deps.demoPacer ?: profile.showVirtualPacer)
    }
    var mapCameraPreset by remember {
        mutableStateOf(
            when (deps.demoCameraPreset?.lowercase()) {
                "street3d" -> ChaseCameraPreset.Street3D
                "lowaero" -> ChaseCameraPreset.LowAero
                "chase3d" -> ChaseCameraPreset.Chase3D
                "overview" -> ChaseCameraPreset.Overview
                else -> ChaseCameraPreset.Street3D
            }
        )
    }
    var mapStyle by remember { mutableStateOf(CockpitMapStyle.Hybrid) }
    var showSimulatorDrawer by remember { mutableStateOf(false) }
    var showEndConfirmation by remember { mutableStateOf(false) }

    val effectiveAtmosphere = atmosphereOverride ?: routeDefaultAtmosphere

    LaunchedEffect(
        rideState.usedSimulator,
        deps.demoHideSimDrawer,
        deps.demoCockpitMode,
        deps.demoWorldCamera,
        deps.demoAtmosphere,
        deps.demoShowPiP,
        deps.demoPacer,
        deps.demoCameraPreset
    ) {
        showSimulatorDrawer = rideState.usedSimulator && !deps.demoHideSimDrawer
        deps.demoCockpitMode?.let { cockpitMode = it }
        deps.demoWorldCamera?.let { worldCamera = it }
        deps.demoAtmosphere?.let { atmosphereOverride = it }
        deps.demoShowPiP?.let { showPiP = it }
        deps.demoPacer?.let { showPacer = it }
        when (deps.demoCameraPreset?.lowercase()) {
            "street3d" -> mapCameraPreset = ChaseCameraPreset.Street3D
            "lowaero" -> mapCameraPreset = ChaseCameraPreset.LowAero
            "chase3d" -> mapCameraPreset = ChaseCameraPreset.Chase3D
            "overview" -> mapCameraPreset = ChaseCameraPreset.Overview
        }
    }

    // Stream live ride telemetry & render settings into the 60fps OpenGL ES 3.0 World Engine
    LaunchedEffect(
        rideState,
        profile,
        worldCamera,
        effectiveAtmosphere,
        showPacer
    ) {
        deps.world3DController.updateTelemetry(
            route = rideState.activeRoute,
            position = rideState.currentPosition,
            profile = profile,
            speedMPS = rideState.speedMPS,
            cadenceRPM = rideState.cadenceRPM,
            powerWatts = rideState.displayedPowerWatts,
            elapsedSeconds = rideState.elapsedSeconds,
            isPaused = rideState.isPaused,
            cameraPreset = worldCamera,
            atmosphere = effectiveAtmosphere,
            showPacer = showPacer
        )
    }

    val route = rideState.activeRoute
    val pos = rideState.currentPosition
    val isWorldPrimary = cockpitMode == CockpitViewMode.World3D
    val showMiniMapInPiP = isWorldPrimary && showPiP && route != null && pos != null
    val showWorldInPiP = !isWorldPrimary && showPiP && route != null && pos != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0F1C))
    ) {
        if (route != null) {
            if (isWorldPrimary) {
                key("fullscreen-3d-world") {
                    World3DSurface(
                        controller = deps.world3DController,
                        interactiveLook = true,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                key("fullscreen-3d-map") {
                    Trail3DMapView(
                        route = route,
                        position = pos,
                        completedPoints = rideState.completedCoordinates,
                        cameraPreset = mapCameraPreset,
                        mapStyle = mapStyle,
                        isMiniMap = false,
                        ghostState = rideState.activeGhostState,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // Subtle top & bottom gradient scrims for crisp telemetry contrast
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.56f), Color.Transparent)
                        )
                    )
            )
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.76f))
                        )
                    )
            )
        }

        // Main HUD overlays
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(top = 8.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TelemetryHudView(
                rideState = rideState,
                profile = profile,
                hasFtmsControl = btState.hasFtmsControl,
                isBridgeActive = bridgeSnapshot.isEnabled && bridgeSnapshot.isActive
            )

            // Live Ghost Delta Pill (when racing a ghost)
            val activeGhost = rideState.activeGhost
            val activeGhostState = rideState.activeGhostState
            if (activeGhost != null && activeGhostState != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    GhostDeltaPill(
                        ghost = activeGhost,
                        ghostState = activeGhostState
                    )
                }
            }

            // Live Segment HUD (Approaching <250m, Active, Completed)
            if (rideState.segmentLivePhase !is SegmentLivePhase.Idle) {
                SegmentHudOverlay(
                    phase = rideState.segmentLivePhase,
                    profile = profile,
                    onOpenLeaderboard = { segId -> deps.openStravaLeaderboard(segId) }
                )
            }

            // Upcoming Turn / Hairpin, Steep-Ramp, Landmark & Pacer gap callout pills cleanly below TelemetryHudView
            if (route != null && pos != null) {
                WorldCalloutPillsRow(
                    route = route,
                    position = pos,
                    nearbyLandmarkName = nearbyLandmarkName,
                    showPacer = showPacer,
                    pacerGapMeters = pacerGapMeters,
                    isWorldPrimary = isWorldPrimary
                )
            }

            if (rideState.routeCompletedBannerShown) {
                RouteCompleteBanner(
                    routeName = route?.name ?: "this route",
                    onLoop = { deps.rideController.continueLooping() },
                    onFinish = { deps.rideController.finishRide() }
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            // Swappable PiP card row (right-aligned, above the status badge)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.Bottom
            ) {
                AnimatedVisibility(
                    visible = showMiniMapInPiP,
                    enter = fadeIn() + scaleIn(initialScale = 0.9f, transformOrigin = TransformOrigin(1f, 1f)),
                    exit = fadeOut() + scaleOut(targetScale = 0.9f, transformOrigin = TransformOrigin(1f, 1f))
                ) {
                    if (route != null && pos != null) {
                        MiniMapPiPCard(
                            headingDegrees = pos.headingDegrees,
                            gradePercent = pos.gradePercent,
                            onSwapToPrimary = { cockpitMode = CockpitViewMode.Map3D },
                            onClose = { showPiP = false }
                        ) {
                            key("pip-mini-map") {
                                Trail3DMapView(
                                    route = route,
                                    position = pos,
                                    completedPoints = rideState.completedCoordinates,
                                    cameraPreset = ChaseCameraPreset.Chase3D,
                                    mapStyle = mapStyle,
                                    isMiniMap = true,
                                    ghostState = rideState.activeGhostState,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showWorldInPiP,
                    enter = fadeIn() + scaleIn(initialScale = 0.9f, transformOrigin = TransformOrigin(1f, 1f)),
                    exit = fadeOut() + scaleOut(targetScale = 0.9f, transformOrigin = TransformOrigin(1f, 1f))
                ) {
                    if (pos != null) {
                        World3DPiPCard(
                            controller = deps.world3DController,
                            headingDegrees = pos.headingDegrees,
                            gradePercent = pos.gradePercent,
                            onSwapToPrimary = { cockpitMode = CockpitViewMode.World3D },
                            onClose = { showPiP = false }
                        )
                    }
                }
            }

            // Full-width biome / DEM / terrain attribution chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start
            ) {
                WorldModeBadge(
                    isWorldPrimary = isWorldPrimary,
                    biome = worldBiome,
                    atmosphere = effectiveAtmosphere
                )
            }

            AnimatedVisibility(
                visible = showSimulatorDrawer && rideState.usedSimulator,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 }
            ) {
                SimulatorControlsOverlay(
                    simulatorState = simState,
                    onPowerChange = { deps.simulator.setTargetSimulatedPowerWatts(it) },
                    onCadenceChange = { deps.simulator.setTargetSimulatedCadenceRPM(it) },
                    onPreset = { w, c -> deps.simulator.applyPreset(w, c) },
                    onClose = { showSimulatorDrawer = false }
                )
            }

            if (pos != null) {
                val remText = "${profile.formatDistance(pos.remainingDistanceMeters, decimals = 1)} left"
                val activeSegId = when (val phase = rideState.segmentLivePhase) {
                    is SegmentLivePhase.Active -> phase.segment.id
                    is SegmentLivePhase.Approaching -> phase.segment.id
                    else -> null
                }
                ElevationProfileHud(
                    bins = rideState.elevationProfile,
                    progressFraction = pos.progressFraction,
                    remainingText = remText,
                    workout = rideState.activeWorkout,
                    workoutProgress = rideState.workoutProgress,
                    segments = rideState.routeSegments,
                    routeTotalDistanceMeters = route?.totalDistanceMeters ?: 0.0,
                    activeSegmentId = activeSegId,
                    ghostState = rideState.activeGhostState
                )
            }

            ControlDock(
                rideState = rideState,
                cockpitMode = cockpitMode,
                worldCamera = worldCamera,
                atmosphere = effectiveAtmosphere,
                showPiP = showPiP,
                showPacer = showPacer,
                showSimulatorDrawer = showSimulatorDrawer,
                mapCameraPreset = mapCameraPreset,
                mapStyle = mapStyle,
                onTogglePause = { deps.rideController.togglePause() },
                onToggleControlMode = { deps.rideController.toggleControlMode() },
                onAdjustErg = { deps.rideController.adjustERG(it) },
                onSkipStep = { deps.rideController.skipWorkoutStep() },
                onToggleSimDrawer = { showSimulatorDrawer = !showSimulatorDrawer },
                onToggleCockpitMode = { cockpitMode = cockpitMode.toggled() },
                onCycleWorldCamera = { worldCamera = worldCamera.next() },
                onCycleAtmosphere = {
                    val next = effectiveAtmosphere.next()
                    atmosphereOverride = next
                    deps.world3DController.setAtmosphereOverride(next)
                },
                onTogglePacer = { showPacer = !showPacer },
                onTogglePiP = { showPiP = !showPiP },
                onCycleMapCamera = { mapCameraPreset = mapCameraPreset.next() },
                onCycleMapStyle = { mapStyle = mapStyle.next() },
                onEndClick = { showEndConfirmation = true }
            )
        }

        // Ride Paused overlay
        if (rideState.isPaused) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(enabled = false) {},
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xFF121826).copy(alpha = 0.92f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PauseCircle,
                        contentDescription = null,
                        tint = BayRideColors.Cyan,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = "Ride Paused",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = { deps.rideController.togglePause() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = BayRideColors.Cyan,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Resume", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { deps.rideController.finishRide() },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Finish Ride", color = BayRideColors.Red, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Post-ride summary sheet
        val finished = rideState.lifecycle as? RideLifecycleState.Finished
        if (finished != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                RideSummarySheet(
                    record = finished.record,
                    deps = deps,
                    onDone = { deps.rideController.dismissRide() }
                )
            }
        }

        // End ride confirmation dialog
        if (showEndConfirmation) {
            AlertDialog(
                onDismissRequest = { showEndConfirmation = false },
                containerColor = BayRideColors.SheetBg,
                titleContentColor = Color.White,
                textContentColor = BayRideColors.TextSecondary,
                title = { Text("Finish this ride?", fontWeight = FontWeight.Bold) },
                text = {
                    Text("Your activity will be saved to history with Health Connect & Strava upload options.")
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showEndConfirmation = false
                            deps.rideController.finishRide()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BayRideColors.Cyan,
                            contentColor = Color.Black
                        )
                    ) {
                        Text("Save & Finish Ride", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEndConfirmation = false }) {
                        Text("Keep Riding", color = Color.White)
                    }
                }
            )
        }
    }
}

@Composable
private fun RouteCompleteBanner(
    routeName: String,
    onLoop: () -> Unit,
    onFinish: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.85f))
            .border(1.dp, BayRideColors.Green.copy(alpha = 0.50f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Flag,
            contentDescription = null,
            tint = BayRideColors.Green,
            modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Route Complete!",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "You reached the end of $routeName.",
                color = BayRideColors.TextSecondary,
                fontSize = 12.sp
            )
        }
        OutlinedButton(onClick = onLoop, shape = RoundedCornerShape(10.dp)) {
            Text("Loop", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Button(
            onClick = onFinish,
            colors = ButtonDefaults.buttonColors(
                containerColor = BayRideColors.Green,
                contentColor = Color.Black
            ),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text("Finish", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ControlDock(
    rideState: RideSessionUiState,
    cockpitMode: CockpitViewMode,
    worldCamera: WorldCameraPreset,
    atmosphere: WorldAtmosphere,
    showPiP: Boolean,
    showPacer: Boolean,
    showSimulatorDrawer: Boolean,
    mapCameraPreset: ChaseCameraPreset,
    mapStyle: CockpitMapStyle,
    onTogglePause: () -> Unit,
    onToggleControlMode: () -> Unit,
    onAdjustErg: (Int) -> Unit,
    onSkipStep: () -> Unit,
    onToggleSimDrawer: () -> Unit,
    onToggleCockpitMode: () -> Unit,
    onCycleWorldCamera: () -> Unit,
    onCycleAtmosphere: () -> Unit,
    onTogglePacer: () -> Unit,
    onTogglePiP: () -> Unit,
    onCycleMapCamera: () -> Unit,
    onCycleMapStyle: () -> Unit,
    onEndClick: () -> Unit
) {
    val scrollState = rememberScrollState()
    val isWorldPrimary = cockpitMode == CockpitViewMode.World3D

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(Color(0xFF0A0F1C).copy(alpha = 0.84f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DockButton(
                icon = if (rideState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                label = if (rideState.isPaused) "Resume" else "Pause",
                tint = Color.White,
                onClick = onTogglePause
            )

            DockButton(
                icon = if (rideState.controlMode == RideControlMode.ERG) Icons.Rounded.Bolt else Icons.Rounded.Terrain,
                label = rideState.controlMode.label,
                tint = if (rideState.controlMode == RideControlMode.ERG) BayRideColors.Orange else BayRideColors.Cyan,
                onClick = onToggleControlMode
            )

            if (rideState.controlMode == RideControlMode.ERG) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DockIconOnly(Icons.Rounded.Remove, "Decrease ERG watts") { onAdjustErg(-5) }
                    val targetW = rideState.workoutProgress?.targetWatts ?: rideState.manualERGTargetWatts
                    Text(
                        text = "${targetW}W",
                        color = BayRideColors.Orange,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    DockIconOnly(Icons.Rounded.Add, "Increase ERG watts") { onAdjustErg(5) }
                    if (rideState.activeWorkout != null) {
                        DockIconOnly(Icons.Rounded.SkipNext, "Skip interval", onClick = onSkipStep)
                    }
                }
            }

            if (rideState.usedSimulator) {
                DockButton(
                    icon = Icons.Rounded.Tune,
                    label = "Sim",
                    tint = if (showSimulatorDrawer) BayRideColors.Cyan else Color.White,
                    onClick = onToggleSimDrawer
                )
            }

            // Primary 3D World <-> 3D Map toggle
            DockButton(
                icon = if (isWorldPrimary) Icons.Rounded.Landscape else Icons.Rounded.Map,
                label = cockpitMode.label,
                tint = if (isWorldPrimary) BayRideColors.Cyan else Color.White,
                onClick = onToggleCockpitMode
            )

            if (isWorldPrimary) {
                DockButton(
                    icon = when (worldCamera) {
                        WorldCameraPreset.RoadPOV -> Icons.Rounded.Visibility
                        WorldCameraPreset.RiderChase -> Icons.AutoMirrored.Rounded.DirectionsBike
                        WorldCameraPreset.ScenicDrone -> Icons.Rounded.Videocam
                    },
                    label = worldCamera.label,
                    tint = Color.White,
                    onClick = onCycleWorldCamera
                )

                DockButton(
                    icon = Icons.Rounded.PictureInPictureAlt,
                    label = "PiP",
                    tint = if (showPiP) BayRideColors.Cyan else Color.White,
                    onClick = onTogglePiP
                )

                DockButton(
                    icon = Icons.Rounded.WbSunny,
                    label = atmosphere.label,
                    tint = Color.White,
                    onClick = onCycleAtmosphere
                )

                DockButton(
                    icon = Icons.AutoMirrored.Rounded.DirectionsBike,
                    label = "Pacer",
                    tint = if (showPacer) BayRideColors.Cyan else Color.White,
                    onClick = onTogglePacer
                )
            } else {
                DockButton(
                    icon = when (mapCameraPreset) {
                        ChaseCameraPreset.Street3D -> Icons.Rounded.Visibility
                        ChaseCameraPreset.LowAero -> Icons.Rounded.Speed
                        ChaseCameraPreset.Chase3D -> Icons.Rounded.Videocam
                        ChaseCameraPreset.Overview -> Icons.Rounded.Map
                    },
                    label = mapCameraPreset.label,
                    tint = Color.White,
                    onClick = onCycleMapCamera
                )

                DockButton(
                    icon = Icons.Rounded.PictureInPictureAlt,
                    label = "PiP",
                    tint = if (showPiP) BayRideColors.Cyan else Color.White,
                    onClick = onTogglePiP
                )

                DockButton(
                    icon = Icons.Rounded.Public,
                    label = mapStyle.label,
                    tint = Color.White,
                    onClick = onCycleMapStyle
                )
            }
        }

        // Pinned End button stays visible on narrow screens (matching iOS)
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(BayRideColors.Red.copy(alpha = 0.88f))
                .clickable(onClick = onEndClick)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "End",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DockButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            color = tint,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun DockIconOnly(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(15.dp)
        )
    }
}
