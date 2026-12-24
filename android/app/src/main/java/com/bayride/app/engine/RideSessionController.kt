package com.bayride.app.engine

import com.bayride.app.bluetooth.BikeComputerBridge
import com.bayride.app.bluetooth.BikeSimulator
import com.bayride.app.bluetooth.BluetoothManager
import com.bayride.app.contracts.BikeBluetoothClient
import com.bayride.app.contracts.BikeSimulatorClient
import com.bayride.app.contracts.RideSessionClient
import com.bayride.app.contracts.RideSessionUiState
import com.bayride.app.model.CompletedSegmentEffort
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.RideControlMode
import com.bayride.app.model.RideLifecycleState
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.SegmentLivePhase
import com.bayride.app.model.StructuredWorkout
import com.bayride.app.model.TacxRoadSurfacePattern
import com.bayride.app.model.TelemetrySample
import com.bayride.app.model.TrailRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class RideSessionController(
    private val bluetooth: BikeBluetoothClient,
    private val simulator: BikeSimulatorClient,
    private val scope: CoroutineScope,
    private val bikeComputerBridge: BikeComputerBridge? = null
) : RideSessionClient {
    companion object {
        private const val MIN_GRADE_PERCENT = -15.0
        private const val MAX_GRADE_PERCENT = 20.0
        private const val TICK_INTERVAL_MS = 100L
    }

    private val _state = MutableStateFlow(RideSessionUiState())
    override val state: StateFlow<RideSessionUiState> = _state.asStateFlow()

    private var profile: RiderProfile = RiderProfile()
    private var workoutEngine: WorkoutEngine? = null
    private val segmentTracker = SegmentTracker()
    private var activeGhostTrack: GhostTrack? = null

    private var tickJob: Job? = null
    private var startEpochMillis: Long = 0L
    private var lastTickNanos: Long = 0L
    private var lastSampleElapsed: Double = -1.0
    private var lastFtmsSendNanos: Long = Long.MIN_VALUE / 2
    private var lastSentGrade: Double = 999.0
    private var lastSentCrr: Double = -1.0
    private var lastSentErg: Int = -1
    private var lastSentRoadSurface: TacxRoadSurfacePattern = TacxRoadSurfacePattern.off
    private var lastElevationMeters: Double = 0.0
    private val recentPower3s = ArrayDeque<Pair<Double, Int>>()
    private val recordedSamples = mutableListOf<TelemetrySample>()
    private val power1HzSeries = mutableListOf<Int>()
    private val completedPoints = mutableListOf<RoutePoint>()
    private var lastCompletedPointIndex: Int = -1
    private var lastCompletedDistanceMeters: Double = -1.0
    private var isLooping: Boolean = false

    override fun updateProfile(profile: RiderProfile) {
        this.profile = profile
        (simulator as? BikeSimulator)?.setActivePresetId(profile.simulatorPresetId)
    }

    override fun startRide(
        route: TrailRoute,
        workout: StructuredWorkout?,
        profile: RiderProfile,
        useSimulator: Boolean,
        ghost: GhostTrack?,
        segments: List<RouteSegment>
    ) {
        stopTimer()
        this.profile = profile
        this.isLooping = false
        this.activeGhostTrack = ghost
        segmentTracker.reset(segments)

        val engine: WorkoutEngine?
        val initialMode: RideControlMode
        val initialBias: Double
        val initialWorkoutProgress: com.bayride.app.model.WorkoutProgress?
        val initialManualErg: Int

        if (workout != null) {
            engine = WorkoutEngine(workout)
            initialMode = RideControlMode.ERG
            initialBias = engine.biasPercent
            initialWorkoutProgress = engine.progress(profile.ftpWatts)
            initialManualErg = initialWorkoutProgress.targetWatts
        } else {
            engine = null
            initialMode = RideControlMode.SIM
            initialBias = 1.0
            initialWorkoutProgress = null
            initialManualErg = (profile.ftpWatts.toDouble() * 0.75).roundToInt()
        }
        this.workoutEngine = engine

        val elevationProfile = RouteEngine.resampleElevationProfile(route = route, bins = 100)
        recentPower3s.clear()
        recordedSamples.clear()
        power1HzSeries.clear()
        completedPoints.clear()
        route.points.firstOrNull()?.let { completedPoints.add(it) }
        lastCompletedPointIndex = if (route.points.isEmpty()) -1 else 0
        lastCompletedDistanceMeters = 0.0

        val startPos = RouteEngine.position(route = route, distanceMeters = 0.0)
        lastElevationMeters = startPos.elevationMeters
        lastSentGrade = 999.0
        lastSentCrr = -1.0
        lastSentErg = -1
        lastSentRoadSurface = TacxRoadSurfacePattern.off
        lastFtmsSendNanos = Long.MIN_VALUE / 2
        lastSampleElapsed = -1.0

        val concreteSim = simulator as? BikeSimulator
        val concreteBle = bluetooth as? BluetoothManager
        if (useSimulator) {
            concreteSim?.setActivePresetId(profile.simulatorPresetId)
            simulator.resetForRide()
        } else {
            bluetooth.sendStartOrResume()
        }

        val initialSupportsTilt = if (useSimulator) {
            concreteSim?.activePreset?.supportsTilt ?: true
        } else {
            concreteBle?.ecosystemState?.value?.supportsPhysicalTilt ?: false
        }
        val initialSupportsRoadFeel = if (useSimulator) {
            concreteSim?.activePreset?.supportsRoadFeel ?: false
        } else {
            concreteBle?.ecosystemState?.value?.supportsRoadFeel ?: false
        }
        val initialProtocolBadge = if (useSimulator) {
            "SIM"
        } else {
            concreteBle?.ecosystemState?.value?.activeProtocolBadge ?: "OFF"
        }

        startEpochMillis = System.currentTimeMillis()
        lastTickNanos = System.nanoTime()

        val initialGhostState = ghost?.let {
            GhostEngine.evaluate(
                track = it,
                route = route,
                riderDistanceMeters = 0.0,
                riderElapsedSeconds = 0.0
            )
        }

        _state.value = RideSessionUiState(
            lifecycle = RideLifecycleState.Riding,
            activeRoute = route,
            activeWorkout = workout,
            currentPosition = startPos,
            completedCoordinates = completedPoints.toList(),
            elevationProfile = elevationProfile,
            controlMode = initialMode,
            manualERGTargetWatts = initialManualErg,
            activeERGTargetWatts = null,
            workoutProgress = initialWorkoutProgress,
            workoutBiasPercent = initialBias,
            displayedPowerWatts = 0,
            rawPowerWatts = 0,
            cadenceRPM = 0.0,
            heartRateBPM = null,
            speedMPS = 0.0,
            distanceMeters = 0.0,
            elevationGainMeters = 0.0,
            elevationLossMeters = 0.0,
            currentGradePercent = startPos.gradePercent,
            commandedTiltPercent = 0.0,
            elapsedSeconds = 0.0,
            movingSeconds = 0.0,
            totalCalories = 0.0,
            routeCompletedBannerShown = false,
            usedSimulator = useSimulator,
            activeGhost = ghost,
            activeGhostState = initialGhostState,
            routeSegments = segments.sortedBy { it.startDistanceMeters },
            segmentLivePhase = SegmentLivePhase.Idle,
            completedSegments = emptyList(),
            activeProtocolBadge = initialProtocolBadge,
            activeSupportsTilt = initialSupportsTilt,
            activeSupportsRoadFeel = initialSupportsRoadFeel,
            activeRoadSurfacePattern = TacxRoadSurfacePattern.off
        )

        applyTrainerCommand(force = true)
        startTimer()
    }

    override fun togglePause() {
        val current = _state.value
        when (current.lifecycle) {
            is RideLifecycleState.Riding -> {
                _state.value = current.copy(lifecycle = RideLifecycleState.Paused)
                stopTimer()
                if (!current.usedSimulator) {
                    bluetooth.sendPause()
                }
            }
            is RideLifecycleState.Paused -> {
                lastTickNanos = System.nanoTime()
                _state.value = current.copy(lifecycle = RideLifecycleState.Riding)
                if (!current.usedSimulator) {
                    bluetooth.sendStartOrResume()
                }
                startTimer()
            }
            else -> Unit
        }
    }

    override fun toggleControlMode() {
        val current = _state.value
        val nextMode: RideControlMode
        val nextManualErg: Int
        if (current.controlMode == RideControlMode.SIM) {
            nextMode = RideControlMode.ERG
            nextManualErg = current.workoutProgress?.targetWatts
                ?: if (current.rawPowerWatts >= 60) current.rawPowerWatts else current.manualERGTargetWatts
        } else {
            nextMode = RideControlMode.SIM
            nextManualErg = current.manualERGTargetWatts
        }
        _state.value = current.copy(
            controlMode = nextMode,
            manualERGTargetWatts = nextManualErg
        )
        applyTrainerCommand(force = true)
    }

    override fun adjustERG(deltaWatts: Int) {
        val current = _state.value
        val engine = workoutEngine
        if (engine != null && current.controlMode == RideControlMode.ERG) {
            engine.adjustBias(if (deltaWatts > 0) 0.05 else -0.05)
            val wp = engine.progress(profile.ftpWatts)
            _state.value = current.copy(
                workoutBiasPercent = engine.biasPercent,
                workoutProgress = wp
            )
        } else {
            val nextErg = (current.manualERGTargetWatts + deltaWatts).coerceIn(40, 1500)
            _state.value = current.copy(manualERGTargetWatts = nextErg)
        }
        applyTrainerCommand(force = true)
    }

    override fun skipWorkoutStep() {
        val engine = workoutEngine ?: return
        val wp = engine.skipToNextStep(profile.ftpWatts)
        _state.value = _state.value.copy(workoutProgress = wp)
        applyTrainerCommand(force = true)
    }

    override fun continueLooping() {
        isLooping = true
        _state.value = _state.value.copy(routeCompletedBannerShown = false)
    }

    override fun finishRide() {
        stopTimer()
        val current = _state.value
        val route = current.activeRoute
        if (route == null) {
            _state.value = current.copy(lifecycle = RideLifecycleState.Idle)
            return
        }

        val endEpochMillis = System.currentTimeMillis()
        val metrics = WorkoutEngine.metrics(
            powerSeries1Hz = power1HzSeries,
            durationSeconds = max(1.0, current.movingSeconds),
            ftp = profile.ftpWatts
        )
        val avgPower = if (power1HzSeries.isEmpty()) {
            0
        } else {
            (power1HzSeries.sumOf { it.toLong() }.toDouble() / power1HzSeries.size.toDouble()).roundToInt()
        }
        val maxPower = recordedSamples.maxOfOrNull { it.powerWatts } ?: 0
        val avgCadence = if (recordedSamples.isEmpty()) {
            0.0
        } else {
            recordedSamples.sumOf { it.cadenceRPM } / recordedSamples.size.toDouble()
        }
        val maxCadence = recordedSamples.maxOfOrNull { it.cadenceRPM } ?: 0.0
        val hrValues = recordedSamples.mapNotNull { it.heartRateBPM }
        val avgHR = if (hrValues.isEmpty()) {
            null
        } else {
            (hrValues.sumOf { it.toLong() }.toDouble() / hrValues.size.toDouble()).roundToInt()
        }
        val maxHR = hrValues.maxOrNull()
        val avgSpeed = if (current.elapsedSeconds > 0.0) {
            current.distanceMeters / current.elapsedSeconds
        } else {
            0.0
        }
        val maxSpeed = recordedSamples.maxOfOrNull { it.speedMetersPerSecond } ?: 0.0

        val concreteSim = simulator as? BikeSimulator
        val concreteBle = bluetooth as? BluetoothManager
        val primaryDevice = if (!current.usedSimulator) concreteBle?.primaryDeviceInfo() else null
        val primaryDeviceName = if (current.usedSimulator) {
            concreteSim?.activePreset?.name ?: "Virtual Simulator"
        } else {
            primaryDevice?.name ?: bluetooth.state.value.connectedBikeName
        }
        val primaryDeviceManufacturer = if (current.usedSimulator) {
            concreteSim?.activePreset?.manufacturer
        } else {
            primaryDevice?.brand
        }
        val primaryDeviceModel = if (current.usedSimulator) {
            concreteSim?.activePreset?.model
        } else {
            primaryDevice?.model
        }
        val recordedDevices = if (current.usedSimulator) {
            emptyList()
        } else {
            concreteBle?.recordedDevicesMetadata().orEmpty()
        }

        val record = RideRecord(
            routeId = route.id,
            routeName = route.name,
            workoutName = current.activeWorkout?.name,
            startEpochMillis = startEpochMillis,
            endEpochMillis = endEpochMillis,
            elapsedSeconds = max(1.0, current.elapsedSeconds),
            movingSeconds = max(1.0, current.movingSeconds),
            totalDistanceMeters = current.distanceMeters,
            totalElevationGainMeters = current.elevationGainMeters,
            totalElevationLossMeters = current.elevationLossMeters,
            averagePowerWatts = avgPower,
            maxPowerWatts = maxPower,
            normalizedPowerWatts = metrics.normalizedPowerWatts,
            averageCadenceRPM = avgCadence,
            maxCadenceRPM = maxCadence,
            averageHeartRateBPM = avgHR,
            maxHeartRateBPM = maxHR,
            averageSpeedMPS = avgSpeed,
            maxSpeedMPS = maxSpeed,
            totalCalories = current.totalCalories,
            intensityFactor = metrics.intensityFactor,
            tss = metrics.tss,
            samples = recordedSamples.toList(),
            savedToHealth = false,
            healthSessionId = null,
            stravaActivityId = null,
            fitFileName = null,
            usedSimulator = current.usedSimulator,
            primaryDeviceName = primaryDeviceName,
            primaryDeviceManufacturer = primaryDeviceManufacturer,
            primaryDeviceModel = primaryDeviceModel,
            connectedDevices = recordedDevices,
            completedSegments = segmentTracker.completedEfforts,
            ghostSummary = activeGhostTrack?.let { g ->
                GhostEngine.buildSummary(
                    track = g,
                    riderElapsedSeconds = max(1.0, current.elapsedSeconds),
                    riderAveragePowerWatts = avgPower
                )
            }
        )

        if (!current.usedSimulator) {
            bluetooth.sendPause()
        }
        _state.value = current.copy(lifecycle = RideLifecycleState.Finished(record))
    }

    override fun dismissRide() {
        stopTimer()
        workoutEngine = null
        activeGhostTrack = null
        segmentTracker.reset(emptyList())
        _state.value = _state.value.copy(
            lifecycle = RideLifecycleState.Idle,
            activeRoute = null,
            activeWorkout = null,
            workoutProgress = null,
            activeERGTargetWatts = null,
            commandedTiltPercent = 0.0,
            activeGhost = null,
            activeGhostState = null,
            routeSegments = emptyList(),
            segmentLivePhase = SegmentLivePhase.Idle,
            completedSegments = emptyList(),
            leftRightBalancePercent = null,
            coreTempCelsius = null,
            virtualGear = null,
            smo2Percent = null,
            drivetrainGearLabel = null,
            activeSupportsRoadFeel = false,
            activeRoadSurfacePattern = TacxRoadSurfacePattern.off
        )
    }

    override fun seedDemoProgress(
        fraction: Double,
        powerWatts: Int,
        cadenceRPM: Double,
        heartRateBPM: Int
    ) {
        val current = _state.value
        val route = current.activeRoute ?: return
        val clampedFrac = fraction.coerceIn(0.05, 0.95)
        val targetDist = route.totalDistanceMeters * clampedFrac

        var gain = 0.0
        var loss = 0.0
        var prevElev: Double? = null
        for (pt in route.points) {
            if (pt.distanceMeters > targetDist) break
            if (prevElev != null) {
                val de = pt.elevationMeters - prevElev
                if (de > 0.0) gain += de else loss += abs(de)
            }
            prevElev = pt.elevationMeters
        }
        val pos = RouteEngine.position(route = route, distanceMeters = targetDist)
        completedPoints.clear()
        completedPoints.addAll(buildCompletedTrack(route, pos))
        lastCompletedPointIndex = pos.pointIndex
        lastCompletedDistanceMeters = pos.distanceMeters

        val physSpeed = PhysicsEngine.steadyStateSpeed(
            powerWatts = powerWatts.toDouble(),
            gradePercent = pos.gradePercent,
            elevationMeters = pos.elevationMeters,
            crr = route.surfaceType.crr,
            totalMassKg = profile.totalMassKg,
            cda = profile.cda
        )
        val speed = max(2.2, physSpeed)
        val avgApproxSpeed = max(3.5, speed * 1.15)
        val elapsed = targetDist / avgApproxSpeed
        val calories = (powerWatts.toDouble() * elapsed) / 1000.0

        val concreteSim = simulator as? BikeSimulator
        val concreteBle = bluetooth as? BluetoothManager
        val supportsTilt = if (current.usedSimulator) {
            concreteSim?.activePreset?.supportsTilt ?: true
        } else {
            concreteBle?.ecosystemState?.value?.supportsPhysicalTilt ?: false
        }
        val minGrade = if (current.usedSimulator) {
            concreteSim?.activePreset?.minGradePercent ?: MIN_GRADE_PERCENT
        } else {
            concreteBle?.ecosystemState?.value?.activeMinGradePercent ?: MIN_GRADE_PERCENT
        }
        val maxGrade = if (current.usedSimulator) {
            concreteSim?.activePreset?.maxGradePercent ?: MAX_GRADE_PERCENT
        } else {
            concreteBle?.ecosystemState?.value?.activeMaxGradePercent ?: MAX_GRADE_PERCENT
        }
        val supportsRoadFeel = if (current.usedSimulator) {
            concreteSim?.activePreset?.supportsRoadFeel ?: false
        } else {
            concreteBle?.ecosystemState?.value?.supportsRoadFeel ?: false
        }
        val roadSurface = if (supportsRoadFeel && profile.roadFeelEnabled) {
            TacxRoadSurfacePattern.from(route.surfaceType)
        } else {
            TacxRoadSurfacePattern.off
        }
        val demoBalance = if (current.usedSimulator && concreteSim?.activePreset?.supportsLeftRightBalance == true) {
            49.4
        } else {
            concreteBle?.ecosystemState?.value?.leftRightBalancePercent
        }
        val protocolBadge = if (current.usedSimulator) {
            concreteSim?.activePreset?.protocolKind?.badgeLabel ?: "SIM"
        } else {
            concreteBle?.ecosystemState?.value?.activeProtocolBadge ?: "OFF"
        }

        val engine = workoutEngine
        val nextWorkoutProgress: com.bayride.app.model.WorkoutProgress?
        val nextActiveErg: Int?
        val nextTilt: Double
        if (engine != null) {
            engine.advance(min(engine.workout.totalDurationSeconds.toDouble() * 0.45, elapsed))
            val wp = engine.progress(profile.ftpWatts)
            nextWorkoutProgress = wp
            nextActiveErg = wp.targetWatts
            nextTilt = 0.0
        } else {
            nextWorkoutProgress = current.workoutProgress
            nextActiveErg = current.activeERGTargetWatts
            val scale = if (pos.gradePercent >= 0.0) {
                profile.trainerDifficulty
            } else {
                profile.trainerDifficulty * profile.downhillGradeScale
            }
            nextTilt = if (supportsTilt) {
                (pos.gradePercent * scale).coerceIn(minGrade, maxGrade)
            } else {
                0.0
            }
        }

        val updatedGhostState = activeGhostTrack?.let { ghost ->
            GhostEngine.evaluate(
                track = ghost,
                route = route,
                riderDistanceMeters = targetDist,
                riderElapsedSeconds = elapsed
            )
        }

        _state.value = current.copy(
            completedCoordinates = completedPoints.toList(),
            currentPosition = pos,
            currentGradePercent = pos.gradePercent,
            distanceMeters = targetDist,
            elevationGainMeters = gain,
            elevationLossMeters = loss,
            speedMPS = speed,
            elapsedSeconds = elapsed,
            movingSeconds = elapsed,
            rawPowerWatts = powerWatts,
            displayedPowerWatts = powerWatts,
            cadenceRPM = cadenceRPM,
            heartRateBPM = heartRateBPM,
            totalCalories = calories,
            workoutProgress = nextWorkoutProgress,
            activeERGTargetWatts = nextActiveErg,
            commandedTiltPercent = nextTilt,
            activeGhostState = updatedGhostState,
            activeProtocolBadge = protocolBadge,
            activeSupportsTilt = supportsTilt,
            activeSupportsRoadFeel = supportsRoadFeel,
            activeRoadSurfacePattern = roadSurface,
            leftRightBalancePercent = demoBalance
        )
    }

    override fun seedDemoGhost(mode: String, route: TrailRoute, profile: RiderProfile) {
        val current = _state.value
        val ghost = when (mode.lowercase()) {
            "kom" -> GhostEngine.physicsTargetTime(
                route = route,
                targetElapsedSeconds = max(60.0, route.totalDistanceMeters / 5.4),
                profile = profile,
                name = "KOM Pacer"
            )
            "qom" -> GhostEngine.physicsTargetTime(
                route = route,
                targetElapsedSeconds = max(60.0, route.totalDistanceMeters / 4.6),
                profile = profile,
                name = "QOM Pacer"
            )
            "wkg" -> GhostEngine.physicsTargetWkg(
                route = route,
                targetWkg = 3.8,
                profile = profile,
                name = "3.8 W/kg Pacer"
            )
            else -> GhostEngine.physicsTargetTime(
                route = route,
                targetElapsedSeconds = max(60.0, current.elapsedSeconds * 2.15 + 18.0),
                profile = profile,
                name = "My PR Ghost"
            )
        }
        activeGhostTrack = ghost
        val eval = GhostEngine.evaluate(
            track = ghost,
            route = route,
            riderDistanceMeters = current.distanceMeters,
            riderElapsedSeconds = current.elapsedSeconds
        )
        _state.value = current.copy(
            activeGhost = ghost,
            activeGhostState = eval
        )
    }

    override fun seedDemoSegment(
        mode: String,
        route: TrailRoute,
        segments: List<RouteSegment>,
        profile: RiderProfile
    ) {
        val current = _state.value
        val seg = segments.firstOrNull() ?: RouteSegment(
            id = "demo_${route.id}",
            routeId = route.id,
            stravaSegmentId = 8109834L,
            name = "${route.name} Climb",
            startDistanceMeters = route.totalDistanceMeters * 0.1,
            endDistanceMeters = route.totalDistanceMeters * 0.9,
            distanceMeters = route.totalDistanceMeters * 0.8,
            averageGradePercent = max(4.0, route.averageGradePercent),
            elevationGainMeters = route.totalElevationGainMeters * 0.85,
            climbCategory = 3,
            startLatitude = route.startCoordinate.latitude,
            startLongitude = route.startCoordinate.longitude,
            endLatitude = route.points.lastOrNull()?.latitude ?: route.startCoordinate.latitude,
            endLongitude = route.points.lastOrNull()?.longitude ?: route.startCoordinate.longitude,
            verifiedStravaId = false,
            prElapsedSeconds = 1180.0,
            komElapsedSeconds = 885.0,
            komDisplay = "14:45",
            qomDisplay = "17:20"
        )
        val effectiveSegs = if (segments.isEmpty()) listOf(seg) else segments.sortedBy { it.startDistanceMeters }
        segmentTracker.reset(effectiveSegs)

        val phase = when (mode.lowercase()) {
            "approaching" -> SegmentLivePhase.Approaching(
                segment = seg,
                distanceToStartMeters = 140.0
            )
            "completed" -> {
                val effort = CompletedSegmentEffort(
                    segmentId = seg.id,
                    stravaSegmentId = seg.stravaSegmentId,
                    name = seg.name,
                    distanceMeters = seg.distanceMeters,
                    averageGradePercent = seg.averageGradePercent,
                    climbCategory = seg.climbCategory,
                    elapsedSeconds = 1152.0,
                    averagePowerWatts = 284,
                    maxPowerWatts = 392,
                    averageHeartRateBPM = 166,
                    prSeconds = seg.prElapsedSeconds ?: 1180.0,
                    komSeconds = seg.komElapsedSeconds ?: 885.0,
                    deltaVsPrSeconds = (seg.prElapsedSeconds ?: 1180.0) - 1152.0,
                    deltaVsKomSeconds = (seg.komElapsedSeconds ?: 885.0) - 1152.0,
                    ghostName = current.activeGhost?.name,
                    deltaVsGhostSeconds = 14.0,
                    isNewLocalPr = true
                )
                SegmentLivePhase.Completed(effort, SegmentEngine.COMPLETED_BANNER_DURATION_SECONDS)
            }
            else -> {
                val remaining = (seg.endDistanceMeters - current.distanceMeters).coerceAtLeast(120.0)
                val segLen = (seg.endDistanceMeters - seg.startDistanceMeters).coerceAtLeast(1.0)
                val progress = ((segLen - remaining) / segLen).coerceIn(0.05, 0.95)
                val ghostState = current.activeGhostState
                val estFinish = ghostState?.estimatedFinishSeconds ?: 1142.0
                SegmentLivePhase.Active(
                    segment = seg,
                    elapsedSeconds = current.elapsedSeconds.coerceAtLeast(240.0),
                    remainingMeters = remaining,
                    progressFraction = progress,
                    ghostState = ghostState,
                    estimatedFinishSeconds = estFinish,
                    requiredWattsToBeatGhost = 278
                )
            }
        }
        segmentTracker.seedDemoPhase(phase)
        _state.value = current.copy(
            routeSegments = effectiveSegs,
            segmentLivePhase = phase,
            completedSegments = segmentTracker.completedEfforts
        )
    }

    override fun seedDemoSummary(route: TrailRoute) {
        stopTimer()
        val endEpoch = System.currentTimeMillis()
        val startEpoch = endEpoch - 1_420_000L
        val count = min(120, route.points.size)
        val samples = ArrayList<TelemetrySample>(count)
        for (i in 0 until count) {
            val idx = if (count > 1) {
                (i.toDouble() / (count - 1).toDouble() * (route.points.size - 1).toDouble()).toInt()
            } else {
                0
            }
            val pt = route.points[idx]
            val tMillis = startEpoch + (i * 11_800L)
            samples.add(
                TelemetrySample(
                    timestampEpochMillis = tMillis,
                    elapsedSeconds = i * 11.8,
                    latitude = pt.latitude,
                    longitude = pt.longitude,
                    elevationMeters = pt.elevationMeters,
                    distanceMeters = pt.distanceMeters,
                    speedMetersPerSecond = 3.9,
                    powerWatts = 255 + (i % 7) * 8,
                    cadenceRPM = 82.0 + (i % 5).toDouble(),
                    heartRateBPM = 158 + (i % 10),
                    gradePercent = pt.gradePercent,
                    commandedTiltPercent = pt.gradePercent,
                    caloriesAccumulated = i * 3.1
                )
            )
        }

        val record = RideRecord(
            routeId = route.id,
            routeName = route.name,
            workoutName = null,
            startEpochMillis = startEpoch,
            endEpochMillis = endEpoch,
            elapsedSeconds = 1420.0,
            movingSeconds = 1408.0,
            totalDistanceMeters = route.totalDistanceMeters,
            totalElevationGainMeters = route.totalElevationGainMeters,
            totalElevationLossMeters = route.totalElevationLossMeters,
            averagePowerWatts = 274,
            maxPowerWatts = 418,
            normalizedPowerWatts = 286,
            averageCadenceRPM = 84.0,
            maxCadenceRPM = 98.0,
            averageHeartRateBPM = 164,
            maxHeartRateBPM = 179,
            averageSpeedMPS = route.totalDistanceMeters / 1420.0,
            maxSpeedMPS = 9.8,
            totalCalories = 389.0,
            intensityFactor = 1.14,
            tss = 51.8,
            samples = samples,
            savedToHealth = false,
            healthSessionId = null,
            stravaActivityId = null,
            fitFileName = null,
            usedSimulator = false
        )

        _state.value = _state.value.copy(
            activeRoute = route,
            lifecycle = RideLifecycleState.Finished(record)
        )
    }

    // MARK: - 10 Hz Physics Loop

    private fun startTimer() {
        stopTimer()
        tickJob = scope.launch {
            while (isActive) {
                delay(TICK_INTERVAL_MS)
                tick()
            }
        }
    }

    private fun stopTimer() {
        tickJob?.cancel()
        tickJob = null
    }

    private fun tick() {
        val current = _state.value
        val route = current.activeRoute ?: return
        if (current.lifecycle !is RideLifecycleState.Riding) return

        val nowNanos = System.nanoTime()
        val nowMillis = System.currentTimeMillis()
        val dt = ((nowNanos - lastTickNanos) / 1_000_000_000.0).coerceIn(0.01, 0.5)
        lastTickNanos = nowNanos
        val elapsedSeconds = current.elapsedSeconds + dt

        // Step virtual bike simulator if enabled
        val concreteSim = simulator as? BikeSimulator
        val concreteBle = bluetooth as? BluetoothManager
        val rawPowerWatts: Int
        val cadenceRPM: Double
        val heartRateBPM: Int?
        val leftRightBalancePercent: Double?
        val coreTempCelsius: Double?
        val virtualGear: Int?
        val smo2Percent: Double?
        val drivetrainGearLabel: String?
        val activeProtocolBadge: String
        val activeSupportsTilt: Boolean
        if (current.usedSimulator) {
            simulator.step(dt = dt, ftp = profile.ftpWatts)
            if (concreteSim != null) {
                val sim = concreteSim.currentSnapshot()
                rawPowerWatts = sim.powerWatts
                cadenceRPM = sim.cadenceRPM
                heartRateBPM = sim.heartRateBPM
                leftRightBalancePercent = sim.leftRightBalancePercent
                coreTempCelsius = sim.coreTempCelsius
                virtualGear = sim.virtualGear
                activeSupportsTilt = concreteSim.activePreset.supportsTilt
            } else {
                val sim = simulator.state.value
                rawPowerWatts = sim.powerWatts
                cadenceRPM = sim.cadenceRPM
                heartRateBPM = sim.heartRateBPM
                leftRightBalancePercent = null
                coreTempCelsius = null
                virtualGear = null
                activeSupportsTilt = true
            }
            smo2Percent = null
            drivetrainGearLabel = null
            activeProtocolBadge = "SIM"
        } else {
            val ble = bluetooth.state.value
            val eco = concreteBle?.ecosystemState?.value
            rawPowerWatts = ble.powerWatts
            cadenceRPM = ble.cadenceRPM
            heartRateBPM = ble.heartRateBPM
            leftRightBalancePercent = eco?.leftRightBalancePercent
            coreTempCelsius = eco?.coreTempCelsius
            virtualGear = eco?.virtualGear
            smo2Percent = eco?.smo2Percent
            drivetrainGearLabel = eco?.drivetrainGearLabel
            activeProtocolBadge = eco?.activeProtocolBadge ?: "OFF"
            activeSupportsTilt = eco?.supportsPhysicalTilt ?: false
        }

        // Update 3-second rolling power display
        recentPower3s.addLast(elapsedSeconds to rawPowerWatts)
        while (recentPower3s.isNotEmpty() && elapsedSeconds - recentPower3s.first().first > 3.0) {
            recentPower3s.removeFirst()
        }
        val displayedPowerWatts = if (profile.powerSmoothing3s && recentPower3s.isNotEmpty()) {
            (recentPower3s.sumOf { it.second.toLong() }.toDouble() / recentPower3s.size.toDouble()).roundToInt()
        } else {
            rawPowerWatts
        }

        // Advance structured workout if active
        val workoutProgress = workoutEngine?.let { engine ->
            engine.advance(dt)
            engine.progress(profile.ftpWatts)
        } ?: current.workoutProgress

        // Determine current route elevation & grade
        val routeDist = route.totalDistanceMeters
        val effectiveRouteDist = if (routeDist > 0.0) {
            if (isLooping) current.distanceMeters % routeDist else min(current.distanceMeters, routeDist)
        } else {
            0.0
        }
        val posBefore = RouteEngine.position(route = route, distanceMeters = effectiveRouteDist)
        val currentGradePercent = posBefore.gradePercent

        // Integrate speed via physics engine
        val nextSpeed = PhysicsEngine.integrateSpeed(
            currentSpeedMPS = current.speedMPS,
            powerWatts = rawPowerWatts.toDouble(),
            gradePercent = currentGradePercent,
            elevationMeters = posBefore.elevationMeters,
            crr = route.surfaceType.crr,
            totalMassKg = profile.totalMassKg,
            cda = profile.cda,
            dt = dt
        )

        val movingSeconds = if (nextSpeed > 0.3 || rawPowerWatts > 5) {
            current.movingSeconds + dt
        } else {
            current.movingSeconds
        }

        val distanceMeters = current.distanceMeters + nextSpeed * dt
        val totalCalories = current.totalCalories + PhysicsEngine.calorieIncrement(
            powerWatts = rawPowerWatts.toDouble(),
            heartRateBPM = heartRateBPM,
            dt = dt
        )

        // Check route completion
        val routeCompletedBannerShown = if (!isLooping && routeDist > 0.0 && distanceMeters >= routeDist) {
            true
        } else {
            current.routeCompletedBannerShown
        }

        // Recompute position on route
        val nextEffectiveDist = if (routeDist > 0.0) {
            if (isLooping) distanceMeters % routeDist else min(distanceMeters, routeDist)
        } else {
            0.0
        }
        val posAfter = RouteEngine.position(route = route, distanceMeters = nextEffectiveDist)

        // Track elevation gain/loss (ignore wrap jump when looping)
        var elevationGainMeters = current.elevationGainMeters
        var elevationLossMeters = current.elevationLossMeters
        val dElev = posAfter.elevationMeters - lastElevationMeters
        if (abs(dElev) < 25.0) {
            if (dElev > 0.0) {
                elevationGainMeters += dElev
            } else {
                elevationLossMeters += abs(dElev)
            }
        }
        lastElevationMeters = posAfter.elevationMeters

        // Update active ghost and segment live phase
        val nextGhostState = activeGhostTrack?.let { ghost ->
            GhostEngine.evaluate(
                track = ghost,
                route = route,
                riderDistanceMeters = nextEffectiveDist,
                riderElapsedSeconds = elapsedSeconds
            )
        }
        val nextSegmentPhase = segmentTracker.update(
            route = route,
            distanceMeters = nextEffectiveDist,
            elapsedSeconds = elapsedSeconds,
            dt = dt,
            powerWatts = rawPowerWatts,
            heartRateBPM = heartRateBPM,
            profile = profile,
            activeGhost = activeGhostTrack
        )

        // Commit updated physics state before issuing rate-limited trainer command
        _state.value = current.copy(
            currentPosition = posAfter,
            workoutProgress = workoutProgress,
            displayedPowerWatts = displayedPowerWatts,
            rawPowerWatts = rawPowerWatts,
            cadenceRPM = cadenceRPM,
            heartRateBPM = heartRateBPM,
            speedMPS = nextSpeed,
            distanceMeters = distanceMeters,
            elevationGainMeters = elevationGainMeters,
            elevationLossMeters = elevationLossMeters,
            currentGradePercent = currentGradePercent,
            elapsedSeconds = elapsedSeconds,
            movingSeconds = movingSeconds,
            totalCalories = totalCalories,
            routeCompletedBannerShown = routeCompletedBannerShown,
            activeGhostState = nextGhostState,
            segmentLivePhase = nextSegmentPhase,
            completedSegments = segmentTracker.completedEfforts,
            activeProtocolBadge = activeProtocolBadge,
            activeSupportsTilt = activeSupportsTilt,
            leftRightBalancePercent = leftRightBalancePercent,
            coreTempCelsius = coreTempCelsius,
            virtualGear = virtualGear,
            smo2Percent = smo2Percent,
            drivetrainGearLabel = drivetrainGearLabel
        )

        // Rate-limited FTMS control commands (max 2 Hz)
        applyTrainerCommand(force = false)

        // Record 1 Hz telemetry sample
        if (elapsedSeconds - lastSampleElapsed >= 1.0) {
            lastSampleElapsed = elapsedSeconds
            power1HzSeries.add(rawPowerWatts)
            val afterCmd = _state.value
            val sample = TelemetrySample(
                timestampEpochMillis = nowMillis,
                elapsedSeconds = elapsedSeconds,
                latitude = posAfter.coordinate.latitude,
                longitude = posAfter.coordinate.longitude,
                elevationMeters = posAfter.elevationMeters,
                distanceMeters = distanceMeters,
                speedMetersPerSecond = nextSpeed,
                powerWatts = rawPowerWatts,
                cadenceRPM = cadenceRPM,
                heartRateBPM = heartRateBPM,
                gradePercent = posAfter.gradePercent,
                commandedTiltPercent = afterCmd.commandedTiltPercent,
                caloriesAccumulated = totalCalories,
                ergTargetWatts = afterCmd.activeERGTargetWatts,
                leftRightBalancePercent = leftRightBalancePercent,
                coreTempCelsius = coreTempCelsius,
                virtualGear = virtualGear
            )
            recordedSamples.add(sample)

            val bridge = bikeComputerBridge
            if (bridge != null && bridge.state.value.isEnabled) {
                bridge.updateTelemetry(
                    powerWatts = rawPowerWatts,
                    cadenceRPM = cadenceRPM,
                    speedMPS = nextSpeed,
                    heartRateBPM = heartRateBPM,
                    leftRightBalancePercent = leftRightBalancePercent,
                    wheelCircumferenceMM = profile.wheelCircumferenceMM
                )
            }

            if (!current.usedSimulator) {
                concreteBle?.updateHeadwindFromTelemetry(
                    heartRateBPM = heartRateBPM,
                    maxHR = profile.maxHeartRate,
                    speedKMH = nextSpeed * 3.6,
                    mode = profile.headwindMode
                )
            }

            // Keep road-locked completed-track polyline points for MapLibre (never cuts corners or freezes)
            if (posAfter.pointIndex != lastCompletedPointIndex ||
                posAfter.distanceMeters < lastCompletedDistanceMeters ||
                (posAfter.distanceMeters - lastCompletedDistanceMeters) >= 4.0
            ) {
                completedPoints.clear()
                completedPoints.addAll(buildCompletedTrack(route, posAfter))
                lastCompletedPointIndex = posAfter.pointIndex
                lastCompletedDistanceMeters = posAfter.distanceMeters
                _state.value = afterCmd.copy(completedCoordinates = completedPoints.toList())
            }
        }
    }

    private fun buildCompletedTrack(
        route: TrailRoute,
        pos: com.bayride.app.model.RoutePosition
    ): List<RoutePoint> {
        if (route.points.isEmpty()) return emptyList()
        val clampedIdx = pos.pointIndex.coerceIn(0, route.points.size - 1)
        val track = ArrayList<RoutePoint>(clampedIdx + 2)
        for (i in 0..clampedIdx) {
            track.add(route.points[i])
        }
        if (pos.distanceMeters > route.points[clampedIdx].distanceMeters + 0.5) {
            track.add(
                RoutePoint(
                    latitude = pos.coordinate.latitude,
                    longitude = pos.coordinate.longitude,
                    elevationMeters = pos.elevationMeters,
                    distanceMeters = pos.distanceMeters,
                    gradePercent = pos.gradePercent,
                    headingDegrees = pos.headingDegrees
                )
            )
        }
        return track
    }

    private fun applyTrainerCommand(force: Boolean) {
        val current = _state.value
        val route = current.activeRoute ?: return
        val nowNanos = System.nanoTime()
        val timeSinceSeconds = if (lastFtmsSendNanos <= Long.MIN_VALUE / 4) {
            Double.POSITIVE_INFINITY
        } else {
            (nowNanos - lastFtmsSendNanos) / 1_000_000_000.0
        }

        val concreteSim = simulator as? BikeSimulator
        val concreteBle = bluetooth as? BluetoothManager
        val supportsTilt = if (current.usedSimulator) {
            concreteSim?.activePreset?.supportsTilt ?: true
        } else {
            concreteBle?.ecosystemState?.value?.supportsPhysicalTilt ?: false
        }
        val minGrade = if (current.usedSimulator) {
            concreteSim?.activePreset?.minGradePercent ?: MIN_GRADE_PERCENT
        } else {
            concreteBle?.ecosystemState?.value?.activeMinGradePercent ?: MIN_GRADE_PERCENT
        }
        val maxGrade = if (current.usedSimulator) {
            concreteSim?.activePreset?.maxGradePercent ?: MAX_GRADE_PERCENT
        } else {
            concreteBle?.ecosystemState?.value?.activeMaxGradePercent ?: MAX_GRADE_PERCENT
        }
        val supportsRoadFeel = if (current.usedSimulator) {
            concreteSim?.activePreset?.supportsRoadFeel ?: false
        } else {
            concreteBle?.ecosystemState?.value?.supportsRoadFeel ?: false
        }

        val targetRoadSurface = if (supportsRoadFeel && current.controlMode == RideControlMode.SIM && profile.roadFeelEnabled) {
            TacxRoadSurfacePattern.from(route.surfaceType)
        } else {
            TacxRoadSurfacePattern.off
        }
        if (supportsRoadFeel && (force || targetRoadSurface != lastSentRoadSurface)) {
            val intensity = (profile.roadFeelIntensity * 100.0).roundToInt().coerceIn(0, 100)
            if (current.usedSimulator) {
                concreteSim?.applyRoadSurface(targetRoadSurface, intensity)
            } else {
                concreteBle?.setRoadSurface(targetRoadSurface, intensity)
            }
            lastSentRoadSurface = targetRoadSurface
        }

        if (current.controlMode == RideControlMode.ERG) {
            val target = current.workoutProgress?.targetWatts ?: current.manualERGTargetWatts
            _state.value = current.copy(
                activeERGTargetWatts = target,
                commandedTiltPercent = 0.0, // Smart bike levels to 0% in ERG mode
                activeSupportsTilt = supportsTilt,
                activeSupportsRoadFeel = supportsRoadFeel,
                activeRoadSurfacePattern = targetRoadSurface
            )
            if (force || target != lastSentErg || timeSinceSeconds >= 3.0) {
                lastSentErg = target
                lastFtmsSendNanos = nowNanos
                if (current.usedSimulator) {
                    simulator.applyERGTarget(watts = target)
                } else {
                    bluetooth.setTargetPower(watts = target)
                }
            }
        } else {
            val scale = if (current.currentGradePercent >= 0.0) {
                profile.trainerDifficulty
            } else {
                profile.trainerDifficulty * profile.downhillGradeScale
            }
            val clampedGrade = (current.currentGradePercent * scale).coerceIn(minGrade, maxGrade)
            val tiltGrade = if (supportsTilt) clampedGrade else 0.0
            _state.value = current.copy(
                activeERGTargetWatts = null,
                commandedTiltPercent = tiltGrade,
                activeSupportsTilt = supportsTilt,
                activeSupportsRoadFeel = supportsRoadFeel,
                activeRoadSurfacePattern = targetRoadSurface
            )
            val crr = route.surfaceType.crr
            val gradeChanged = abs(clampedGrade - lastSentGrade) >= 0.1
            val crrChanged = abs(crr - lastSentCrr) >= 0.0001
            if (force || ((gradeChanged || crrChanged) && timeSinceSeconds >= 0.5) || timeSinceSeconds >= 2.0) {
                lastSentGrade = clampedGrade
                lastSentCrr = crr
                lastFtmsSendNanos = nowNanos
                if (current.usedSimulator) {
                    simulator.applySimulationParameters(gradePercent = clampedGrade, crr = crr)
                } else {
                    bluetooth.setSimulationParameters(gradePercent = clampedGrade, crr = crr)
                }
            }
        }
    }
}
