package com.bayride.app

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.bayride.app.bluetooth.BikeComputerBridge
import com.bayride.app.bluetooth.BikeSimulator
import com.bayride.app.bluetooth.BluetoothManager
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.contracts.BleEcosystemUiSnapshot
import com.bayride.app.contracts.BridgeUiSnapshot
import com.bayride.app.engine.GpxParser
import com.bayride.app.engine.RideSessionController
import com.bayride.app.engine.RouteEngine
import com.bayride.app.engine.SegmentEngine
import com.bayride.app.integrations.FitFileDecoder
import com.bayride.app.integrations.GhostFileCodec
import com.bayride.app.integrations.HealthConnectService
import com.bayride.app.integrations.RideHistoryStore
import com.bayride.app.integrations.StravaService
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.SegmentSource
import com.bayride.app.model.StructuredWorkout
import com.bayride.app.model.TrailRoute
import com.bayride.app.model.WorkoutLibrary
import com.bayride.app.world3d.CockpitViewMode
import com.bayride.app.world3d.World3DSessionController
import com.bayride.app.world3d.WorldAtmosphere
import com.bayride.app.world3d.WorldCameraPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream

/**
 * Application-wide state container wiring all BayRide services together into [BayRideUiDependencies].
 */
class BayRideAppState(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val bluetooth = BluetoothManager(appContext)
    val simulator = BikeSimulator()
    val bikeComputerBridge = BikeComputerBridge(appContext)
    val rideController = RideSessionController(
        bluetooth = bluetooth,
        simulator = simulator,
        scope = scope,
        bikeComputerBridge = bikeComputerBridge
    )
    val healthService = HealthConnectService(appContext)
    val stravaService = StravaService(appContext)
    val historyStore = RideHistoryStore(appContext)
    val world3DController = World3DSessionController(
        context = appContext,
        scope = scope
    )

    val bleEcosystemSnapshot: StateFlow<BleEcosystemUiSnapshot> = bluetooth.ecosystemState
        .map { eco ->
            BleEcosystemUiSnapshot(
                discoveredSensors = eco.discoveredSensors,
                scanAllBleDevices = eco.scanAllBleDevices,
                connectedDevices = eco.connectedDevices,
                slotStates = eco.slotStates,
                activeControlProtocol = eco.activeControlProtocol,
                leftRightBalancePercent = eco.leftRightBalancePercent,
                hrvRmssdMs = eco.hrvRmssdMs,
                coreTempCelsius = eco.coreTempCelsius,
                steeringAngleDegrees = eco.steeringAngleDegrees,
                virtualGear = eco.virtualGear,
                fanSpeedPercent = eco.fanSpeedPercent,
                hrmContactDetected = eco.hrmContactDetected,
                powerSourceLabel = eco.powerSourceLabel,
                activeProtocolBadge = eco.activeProtocolBadge,
                activeRoadSurfacePattern = eco.activeRoadSurfacePattern,
                smo2Percent = eco.smo2Percent,
                radarThreatCount = eco.radarThreatCount,
                radarNearestMeters = eco.radarNearestMeters,
                drivetrainGearLabel = eco.drivetrainGearLabel,
                tirePressurePSI = eco.tirePressurePSI,
                supportsRoadFeel = eco.supportsRoadFeel,
                supportsDownhillDrive = eco.supportsDownhillDrive,
                supportsPhysicalTilt = eco.supportsPhysicalTilt,
                activeMinGradePercent = eco.activeMinGradePercent,
                activeMaxGradePercent = eco.activeMaxGradePercent,
                hasAnyPowerSource = eco.hasAnyPowerSource
            )
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = BleEcosystemUiSnapshot()
        )

    val bridgeSnapshot: StateFlow<BridgeUiSnapshot> = bikeComputerBridge.state
        .map { b ->
            BridgeUiSnapshot(
                isEnabled = b.isEnabled,
                broadcastName = b.broadcastName,
                broadcastHeartRate = b.broadcastHeartRate,
                statusLabel = b.bridgeState.label,
                isActive = b.bridgeState.isActive,
                subscriberCount = b.subscriberCount,
                packetsSent = b.packetsSent,
                statusMessage = b.statusMessage
            )
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = BridgeUiSnapshot()
        )

    private val _profile = MutableStateFlow(loadProfile())
    val profile: StateFlow<RiderProfile> = _profile.asStateFlow()

    private val _bundledRoutes = MutableStateFlow<List<TrailRoute>>(emptyList())
    val bundledRoutes: StateFlow<List<TrailRoute>> = _bundledRoutes.asStateFlow()

    private val _bundledSegments = MutableStateFlow<List<RouteSegment>>(emptyList())
    val bundledSegments: StateFlow<List<RouteSegment>> = _bundledSegments.asStateFlow()

    val allRoutes: StateFlow<List<TrailRoute>> = combine(
        historyStore.state,
        _bundledRoutes
    ) { history, bundled ->
        history.customRoutes + bundled
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = emptyList()
    )

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _demoHideSimDrawer = MutableStateFlow(false)
    val demoHideSimDrawer: StateFlow<Boolean> = _demoHideSimDrawer.asStateFlow()

    private val _demoCockpitMode = MutableStateFlow<CockpitViewMode?>(null)
    val demoCockpitMode: StateFlow<CockpitViewMode?> = _demoCockpitMode.asStateFlow()

    private val _demoWorldCamera = MutableStateFlow<WorldCameraPreset?>(null)
    val demoWorldCamera: StateFlow<WorldCameraPreset?> = _demoWorldCamera.asStateFlow()

    private val _demoAtmosphere = MutableStateFlow<WorldAtmosphere?>(null)
    val demoAtmosphere: StateFlow<WorldAtmosphere?> = _demoAtmosphere.asStateFlow()

    private val _demoShowPiP = MutableStateFlow<Boolean?>(null)
    val demoShowPiP: StateFlow<Boolean?> = _demoShowPiP.asStateFlow()

    private val _demoPacer = MutableStateFlow<Boolean?>(null)
    val demoPacer: StateFlow<Boolean?> = _demoPacer.asStateFlow()

    private val _demoGhost = MutableStateFlow<String?>(null)
    val demoGhost: StateFlow<String?> = _demoGhost.asStateFlow()

    private val _demoSegment = MutableStateFlow<String?>(null)
    val demoSegment: StateFlow<String?> = _demoSegment.asStateFlow()

    private val _demoPreset = MutableStateFlow<String?>(null)
    val demoPreset: StateFlow<String?> = _demoPreset.asStateFlow()

    private val _demoCameraPreset = MutableStateFlow<String?>(null)
    val demoCameraPreset: StateFlow<String?> = _demoCameraPreset.asStateFlow()

    init {
        syncProfileToSubsystems(_profile.value)
        _bundledRoutes.value = runCatching {
            RouteEngine.loadBundledRoutes(appContext.assets)
        }.onFailure {
            Log.e(TAG, "Failed to load bundled routes from assets/routes", it)
        }.getOrDefault(emptyList())
        _bundledSegments.value = runCatching {
            SegmentEngine.loadBundledSegments(appContext.assets)
        }.onFailure {
            Log.w(TAG, "No bundled segments loaded from assets/segments", it)
        }.getOrDefault(emptyList())

        // Preload 3D world geometry immediately whenever a ride becomes active
        scope.launch {
            rideController.state.collect { state ->
                val route = state.activeRoute
                if (state.isActiveRidePresented && route != null) {
                    world3DController.loadRoute(route, state.currentPosition?.distanceMeters ?: 0.0)
                } else {
                    world3DController.reset()
                }
            }
        }

        refreshHealthStatusAsync()
    }

    fun updateProfile(newProfile: RiderProfile) {
        _profile.value = newProfile
        syncProfileToSubsystems(newProfile)
        saveProfile(newProfile)
    }

    private fun syncProfileToSubsystems(p: RiderProfile) {
        rideController.updateProfile(p)
        bluetooth.setWheelCircumferenceMM(p.wheelCircumferenceMM)
        bluetooth.setClassicTrainerCurveId(p.classicTrainerCurveId)
        bluetooth.setPreferPowerMeterSource(p.preferPowerMeterSource)
        simulator.setActivePresetId(p.simulatorPresetId)
        val bridgeEnabled = bikeComputerBridge.state.value.isEnabled
        if (p.enableBikeComputerBridge && !bridgeEnabled) {
            bikeComputerBridge.startBroadcasting()
        } else if (!p.enableBikeComputerBridge && bridgeEnabled) {
            bikeComputerBridge.stopBroadcasting()
        }
    }

    fun setSelectedTab(tab: Int) {
        _selectedTab.value = tab.coerceIn(0, 4)
    }

    fun segmentsForRoute(route: TrailRoute): List<RouteSegment> {
        val bundled = SegmentEngine.segmentsForRoute(_bundledSegments.value, route.id)
        val starred = stravaService.state.value.starredSegments
        val matched = if (starred.isNotEmpty()) {
            SegmentEngine.matchStravaSegments(starred, route, source = SegmentSource.StravaStarred)
        } else {
            emptyList()
        }
        return SegmentEngine.mergeSegments(bundled, matched)
    }

    fun launchRide(route: TrailRoute, workout: StructuredWorkout?) {
        launchRideWithGhost(route, workout, null, segmentsForRoute(route))
    }

    fun launchRideWithGhost(
        route: TrailRoute,
        workout: StructuredWorkout?,
        ghost: GhostTrack?,
        segments: List<RouteSegment>
    ) {
        val hasPower = bluetooth.ecosystemState.value.hasAnyPowerSource || bluetooth.state.value.bikeState.isConnected
        val useSim = simulator.state.value.isEnabled || !hasPower
        rideController.startRide(
            route = route,
            workout = workout,
            profile = _profile.value,
            useSimulator = useSim,
            ghost = ghost,
            segments = segments
        )
    }

    fun importGhostStream(inputStream: InputStream, fallbackName: String): Result<GhostTrack> {
        val ext = fallbackName.substringAfterLast('.', "").lowercase().takeIf { it.isNotBlank() }
        return GhostFileCodec.decodeStream(inputStream, fallbackName, ext)
    }

    fun importGpxStream(inputStream: InputStream, fallbackName: String): Result<TrailRoute> {
        return GpxParser.parse(
            inputStream = inputStream,
            fallbackName = fallbackName
        ).onSuccess { route ->
            historyStore.addCustomRoute(route)
        }
    }

    fun importRouteStream(inputStream: InputStream, fallbackName: String): Result<TrailRoute> {
        val ext = fallbackName.substringAfterLast('.', "").lowercase()
        val result = if (ext == "fit") {
            runCatching { inputStream.readBytes() }.fold(
                onSuccess = { bytes -> FitFileDecoder.parseRoute(bytes, fallbackName) },
                onFailure = { Result.failure(it) }
            )
        } else {
            GpxParser.parse(inputStream = inputStream, fallbackName = fallbackName)
        }
        return result.onSuccess { route ->
            historyStore.addCustomRoute(route)
        }
    }

    fun refreshHealthStatusAsync() {
        healthService.refreshStatus()
        scope.launch {
            runCatching { healthService.hasAllPermissions() }
        }
    }

    fun applyDemoLaunchOptions(
        screen: String?,
        routeId: String?,
        workoutId: String?,
        progress: Double?,
        powerWatts: Int?,
        hideSimDrawer: Boolean,
        cockpitMode: CockpitViewMode? = null,
        worldCamera: WorldCameraPreset? = null,
        atmosphere: WorldAtmosphere? = null,
        showPiP: Boolean? = null,
        showPacer: Boolean? = null,
        demoGhost: String? = null,
        demoSegment: String? = null,
        demoPreset: String? = null,
        demoCameraPreset: String? = null
    ) {
        _demoHideSimDrawer.value = hideSimDrawer
        _demoCockpitMode.value = cockpitMode
        _demoWorldCamera.value = worldCamera
        _demoAtmosphere.value = atmosphere
        _demoShowPiP.value = showPiP
        _demoPacer.value = showPacer
        _demoGhost.value = demoGhost
        _demoSegment.value = demoSegment
        _demoPreset.value = demoPreset
        _demoCameraPreset.value = demoCameraPreset

        if (!demoPreset.isNullOrBlank() && BikeSimulator.presets.any { it.id == demoPreset }) {
            updateProfile(_profile.value.copy(simulatorPresetId = demoPreset))
            simulator.setActivePresetId(demoPreset)
        }

        if (screen.isNullOrBlank()) return

        val availableRoutes = historyStore.state.value.customRoutes + _bundledRoutes.value
        when (screen.lowercase()) {
            "routes" -> {
                rideController.dismissRide()
                setSelectedTab(0)
            }
            "workouts" -> {
                rideController.dismissRide()
                setSelectedTab(1)
            }
            "history" -> {
                rideController.dismissRide()
                setSelectedTab(2)
            }
            "settings", "sensors" -> {
                rideController.dismissRide()
                setSelectedTab(3)
            }
            "catalog" -> {
                rideController.dismissRide()
                setSelectedTab(4)
            }
            "cockpit" -> {
                val targetId = routeId?.takeIf { it.isNotBlank() } ?: "hawk_hill"
                val route = availableRoutes.firstOrNull { it.id == targetId }
                    ?: availableRoutes.firstOrNull()
                    ?: return
                val workout = workoutId
                    ?.takeIf { it.isNotBlank() }
                    ?.let { id -> WorkoutLibrary.builtInWorkouts.firstOrNull { it.id == id } }
                val frac = progress ?: 0.45
                val power = powerWatts ?: 268
                val routeSegs = segmentsForRoute(route)
                rideController.startRide(
                    route = route,
                    workout = workout,
                    profile = _profile.value,
                    useSimulator = true,
                    segments = routeSegs
                )
                simulator.applyPreset(watts = power.toDouble(), cadence = 87.0)
                rideController.seedDemoProgress(
                    fraction = frac,
                    powerWatts = power,
                    cadenceRPM = 87.0,
                    heartRateBPM = 162
                )
                if (!demoGhost.isNullOrBlank()) {
                    rideController.seedDemoGhost(demoGhost, route, _profile.value)
                }
                if (!demoSegment.isNullOrBlank()) {
                    rideController.seedDemoSegment(demoSegment, route, routeSegs, _profile.value)
                }
                world3DController.loadRoute(route, route.totalDistanceMeters * frac.coerceIn(0.05, 0.95))
            }

            "summary" -> {
                val targetId = routeId?.takeIf { it.isNotBlank() } ?: "old_la_honda"
                val route = availableRoutes.firstOrNull { it.id == targetId }
                    ?: availableRoutes.firstOrNull()
                    ?: return
                rideController.seedDemoSummary(route)
            }
        }
    }

    fun buildUiDependencies(
        shareFitFile: (File) -> Unit,
        requestBlePermissions: () -> Unit,
        launchHealthPermissions: () -> Unit,
        launchStravaOAuth: () -> Unit,
        openExternalUrl: (String) -> Unit,
        shareGhostFile: (GhostTrack) -> Result<Unit> = { Result.failure(IllegalStateException("Ghost share unavailable")) },
        exportFitCourse: (TrailRoute) -> Result<Unit> = { Result.failure(IllegalStateException("FIT course export unavailable")) },
        openStravaLeaderboard: (Long) -> Unit = { id -> openExternalUrl(SegmentEngine.stravaLeaderboardWebUrl(id)) },
        demoHideSimDrawer: Boolean = _demoHideSimDrawer.value,
        demoCockpitMode: CockpitViewMode? = _demoCockpitMode.value,
        demoWorldCamera: WorldCameraPreset? = _demoWorldCamera.value,
        demoAtmosphere: WorldAtmosphere? = _demoAtmosphere.value,
        demoShowPiP: Boolean? = _demoShowPiP.value,
        demoPacer: Boolean? = _demoPacer.value,
        demoGhost: String? = _demoGhost.value,
        demoSegment: String? = _demoSegment.value,
        demoPreset: String? = _demoPreset.value,
        demoCameraPreset: String? = _demoCameraPreset.value
    ): BayRideUiDependencies = BayRideUiDependencies(
        profile = profile,
        updateProfile = ::updateProfile,
        bundledRoutes = bundledRoutes,
        allRoutes = allRoutes,
        selectedTab = selectedTab,
        setSelectedTab = ::setSelectedTab,
        bluetooth = bluetooth,
        simulator = simulator,
        rideController = rideController,
        healthService = healthService,
        stravaService = stravaService,
        historyStore = historyStore,
        launchRide = ::launchRide,
        importGpxStream = ::importGpxStream,
        importRouteStream = ::importRouteStream,
        exportFitCourse = exportFitCourse,
        shareFitFile = shareFitFile,
        requestBlePermissions = requestBlePermissions,
        launchHealthPermissions = launchHealthPermissions,
        launchStravaOAuth = launchStravaOAuth,
        openExternalUrl = openExternalUrl,
        world3DController = world3DController,
        demoHideSimDrawer = demoHideSimDrawer,
        demoCockpitMode = demoCockpitMode,
        demoWorldCamera = demoWorldCamera,
        demoAtmosphere = demoAtmosphere,
        demoShowPiP = demoShowPiP,
        demoPacer = demoPacer,
        bundledSegments = bundledSegments,
        segmentsForRoute = ::segmentsForRoute,
        launchRideWithGhost = ::launchRideWithGhost,
        importGhostStream = ::importGhostStream,
        shareGhostFile = shareGhostFile,
        openStravaLeaderboard = openStravaLeaderboard,
        demoGhost = demoGhost,
        demoSegment = demoSegment,
        demoPreset = demoPreset,
        demoCameraPreset = demoCameraPreset,
        bleEcosystem = bleEcosystemSnapshot,
        setScanAllBleDevices = bluetooth::setScanAllBleDevices,
        connectSensorToSlot = bluetooth::connect,
        disconnectSlot = bluetooth::disconnect,
        disconnectAllSensors = bluetooth::disconnectAll,
        calibratePowerMeter = bluetooth::calibratePowerMeter,
        setResistanceLevel = bluetooth::setResistanceLevel,
        setRoadSurface = bluetooth::setRoadSurface,
        setHeadwindSpeed = bluetooth::setHeadwindSpeed,
        setHeadwindMode = { mode ->
            bluetooth.updateHeadwindFromTelemetry(
                heartRateBPM = bluetooth.state.value.heartRateBPM,
                maxHR = _profile.value.maxHeartRate,
                speedKMH = bluetooth.state.value.speedKMH,
                mode = mode
            )
        },
        bridgeState = bridgeSnapshot,
        setBridgeEnabled = { enabled ->
            if (enabled) bikeComputerBridge.startBroadcasting() else bikeComputerBridge.stopBroadcasting()
        },
        setBridgeBroadcastName = bikeComputerBridge::setBroadcastName,
        setBridgeBroadcastHeartRate = bikeComputerBridge::setBroadcastHeartRate,
        activeSimulatorPresetId = simulator.activePresetId,
        setSimulatorPresetId = simulator::setActivePresetId,
        simulatorRoadSurface = simulator.activeRoadSurfacePattern,
        applySimulatorRoadSurface = simulator::applyRoadSurface
    )

    fun cleanup() {
        runCatching { world3DController.reset() }
        runCatching { rideController.dismissRide() }
        runCatching { bikeComputerBridge.cleanup() }
        runCatching { bluetooth.cleanup() }
        scope.cancel()
    }

    private fun loadProfile(): RiderProfile {
        val raw = prefs.getString(PROFILE_KEY, null) ?: return RiderProfile()
        return runCatching { json.decodeFromString<RiderProfile>(raw) }
            .onFailure { Log.w(TAG, "Failed to decode RiderProfile, using default", it) }
            .getOrDefault(RiderProfile())
    }

    private fun saveProfile(profile: RiderProfile) {
        runCatching {
            prefs.edit().putString(PROFILE_KEY, json.encodeToString(profile)).apply()
        }.onFailure {
            Log.w(TAG, "Failed to save RiderProfile", it)
        }
    }

    companion object {
        private const val TAG = "BayRideAppState"
        private const val PREFS_NAME = "bayride_prefs"
        private const val PROFILE_KEY = "bayride.riderProfile"
    }
}
