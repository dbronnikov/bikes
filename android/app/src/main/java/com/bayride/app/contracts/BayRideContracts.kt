package com.bayride.app.contracts

import com.bayride.app.engine.SegmentEngine
import com.bayride.app.model.BluetoothAvailability
import com.bayride.app.model.CompletedSegmentEffort
import com.bayride.app.model.DiscoveredSensor
import com.bayride.app.model.ElevationBin
import com.bayride.app.model.GhostLiveState
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.ImportedStravaRoute
import com.bayride.app.model.RideControlMode
import com.bayride.app.model.RideLifecycleState
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.RoutePosition
import com.bayride.app.model.RouteSegment
import com.bayride.app.model.SegmentLivePhase
import com.bayride.app.model.SensorConnectionState
import com.bayride.app.model.StravaAthleteProfile
import com.bayride.app.model.StravaDetailedSegment
import com.bayride.app.model.StravaRouteSummary
import com.bayride.app.model.StravaSegmentEffort
import com.bayride.app.model.StravaSegmentEffortsResult
import com.bayride.app.model.StravaStreamSet
import com.bayride.app.model.StravaSummarySegment
import com.bayride.app.model.StructuredWorkout
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TacxRoadSurfacePattern
import com.bayride.app.model.TrailRoute
import com.bayride.app.model.WorkoutProgress
import com.bayride.app.model.ConnectedDeviceInfo
import com.bayride.app.model.DeviceProtocolKind
import com.bayride.app.model.HeadwindControlMode
import com.bayride.app.model.SensorSlot
import com.bayride.app.world3d.CockpitViewMode
import com.bayride.app.world3d.World3DSessionController
import com.bayride.app.world3d.WorldAtmosphere
import com.bayride.app.world3d.WorldCameraPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.InputStream

data class BluetoothUiState(
    val availability: BluetoothAvailability = BluetoothAvailability.Unknown,
    val isScanning: Boolean = false,
    val discoveredBikes: List<DiscoveredSensor> = emptyList(),
    val discoveredHrms: List<DiscoveredSensor> = emptyList(),
    val bikeState: SensorConnectionState = SensorConnectionState.Disconnected,
    val connectedBikeName: String? = null,
    val hasFtmsControl: Boolean = false,
    val hrmState: SensorConnectionState = SensorConnectionState.Disconnected,
    val connectedHrmName: String? = null,
    val powerWatts: Int = 0,
    val cadenceRPM: Double = 0.0,
    val speedKMH: Double = 0.0,
    val heartRateBPM: Int? = null,
    val lastGradeCommandPercent: Double = 0.0,
    val lastTargetPowerWatts: Int? = null,
    val lastControlMessage: String = "Idle"
)

interface BikeBluetoothClient {
    val state: StateFlow<BluetoothUiState>
    fun startScanning()
    fun stopScanning()
    fun connectBike(id: String)
    fun disconnectBike()
    fun connectHrm(id: String)
    fun disconnectHrm()
    fun setSimulationParameters(
        gradePercent: Double,
        crr: Double,
        windSpeedMPS: Double = 0.0,
        cw: Double = 0.51
    )
    fun setTargetPower(watts: Int)
    fun sendStartOrResume()
    fun sendPause()
}

data class SimulatorUiState(
    val isEnabled: Boolean = true,
    val targetSimulatedPowerWatts: Double = 210.0,
    val targetSimulatedCadenceRPM: Double = 86.0,
    val powerWatts: Int = 0,
    val cadenceRPM: Double = 0.0,
    val heartRateBPM: Int = 68,
    val commandedGradePercent: Double = 0.0,
    val commandedCrr: Double = SurfaceType.pavedSmooth.crr,
    val ergTargetWatts: Int? = null
)

interface BikeSimulatorClient {
    val state: StateFlow<SimulatorUiState>
    fun setEnabled(enabled: Boolean)
    fun setTargetSimulatedPowerWatts(watts: Double)
    fun setTargetSimulatedCadenceRPM(rpm: Double)
    fun applyPreset(watts: Double, cadence: Double)
    fun resetForRide()
    fun applySimulationParameters(gradePercent: Double, crr: Double)
    fun applyERGTarget(watts: Int)
    fun step(dt: Double, ftp: Int)
}

data class RideSessionUiState(
    val lifecycle: RideLifecycleState = RideLifecycleState.Idle,
    val activeRoute: TrailRoute? = null,
    val activeWorkout: StructuredWorkout? = null,
    val currentPosition: RoutePosition? = null,
    val completedCoordinates: List<RoutePoint> = emptyList(),
    val elevationProfile: List<ElevationBin> = emptyList(),
    val controlMode: RideControlMode = RideControlMode.SIM,
    val manualERGTargetWatts: Int = 200,
    val activeERGTargetWatts: Int? = null,
    val workoutProgress: WorkoutProgress? = null,
    val workoutBiasPercent: Double = 1.0,
    val displayedPowerWatts: Int = 0,
    val rawPowerWatts: Int = 0,
    val cadenceRPM: Double = 0.0,
    val heartRateBPM: Int? = null,
    val speedMPS: Double = 0.0,
    val distanceMeters: Double = 0.0,
    val elevationGainMeters: Double = 0.0,
    val elevationLossMeters: Double = 0.0,
    val currentGradePercent: Double = 0.0,
    val commandedTiltPercent: Double = 0.0,
    val elapsedSeconds: Double = 0.0,
    val movingSeconds: Double = 0.0,
    val totalCalories: Double = 0.0,
    val routeCompletedBannerShown: Boolean = false,
    val usedSimulator: Boolean = false,
    val activeGhost: GhostTrack? = null,
    val activeGhostState: GhostLiveState? = null,
    val routeSegments: List<RouteSegment> = emptyList(),
    val segmentLivePhase: SegmentLivePhase = SegmentLivePhase.Idle,
    val completedSegments: List<CompletedSegmentEffort> = emptyList(),
    val activeProtocolBadge: String = "",
    val activeSupportsTilt: Boolean = true,
    val leftRightBalancePercent: Double? = null,
    val coreTempCelsius: Double? = null,
    val virtualGear: Int? = null,
    val smo2Percent: Double? = null,
    val drivetrainGearLabel: String? = null,
    val activeSupportsRoadFeel: Boolean = false,
    val activeRoadSurfacePattern: TacxRoadSurfacePattern = TacxRoadSurfacePattern.off
) {
    val isActiveRidePresented: Boolean
        get() = lifecycle !is RideLifecycleState.Idle

    val isPaused: Boolean
        get() = lifecycle is RideLifecycleState.Paused
}

interface RideSessionClient {
    val state: StateFlow<RideSessionUiState>
    fun updateProfile(profile: RiderProfile)
    fun startRide(
        route: TrailRoute,
        workout: StructuredWorkout?,
        profile: RiderProfile,
        useSimulator: Boolean,
        ghost: GhostTrack? = null,
        segments: List<RouteSegment> = emptyList()
    )
    fun togglePause()
    fun toggleControlMode()
    fun adjustERG(deltaWatts: Int)
    fun skipWorkoutStep()
    fun continueLooping()
    fun finishRide()
    fun dismissRide()
    fun seedDemoProgress(
        fraction: Double,
        powerWatts: Int,
        cadenceRPM: Double,
        heartRateBPM: Int
    )
    fun seedDemoSummary(route: TrailRoute)
    fun seedDemoGhost(mode: String, route: TrailRoute, profile: RiderProfile) {}
    fun seedDemoSegment(mode: String, route: TrailRoute, segments: List<RouteSegment>, profile: RiderProfile) {}
}

data class HealthUiState(
    val isAvailable: Boolean = false,
    val isAuthorized: Boolean = false,
    val needsInstall: Boolean = false,
    val statusMessage: String = "Not connected"
)

interface HealthConnectClientService {
    val state: StateFlow<HealthUiState>
    val requiredPermissions: Set<String>
    fun refreshStatus()
    suspend fun hasAllPermissions(): Boolean
    suspend fun fetchLatestFTP(): Int?
    suspend fun saveRide(ride: RideRecord, includeRoute: Boolean): Result<String>
}

data class StravaUiState(
    val clientId: String = "",
    val clientSecret: String = "",
    val isConnected: Boolean = false,
    val athleteName: String? = null,
    val statusMessage: String = "Not connected",
    val grantedScope: String? = null,
    val needsScopeUpgrade: Boolean = false,
    val athleteId: Long? = null,
    val isSubscriber: Boolean = false,
    val starredSegments: List<StravaSummarySegment> = emptyList(),
    val stravaRoutes: List<StravaRouteSummary> = emptyList(),
    val cachedEntryCount: Int = 0
)

interface StravaClientService {
    val state: StateFlow<StravaUiState>
    fun updateCredentials(clientId: String, clientSecret: String)
    fun buildAuthorizationUrl(): Result<String>
    fun buildScopeUpgradeAuthorizationUrl(): Result<String> = buildAuthorizationUrl()
    suspend fun handleOAuthRedirect(callbackUri: String): Result<Unit>
    fun disconnect()
    suspend fun uploadRide(
        ride: RideRecord,
        fitData: ByteArray,
        sportType: String = "VirtualRide"
    ): Result<Long>

    suspend fun fetchAthleteProfile(): Result<StravaAthleteProfile> =
        Result.failure(IllegalStateException("Strava profile unavailable"))

    suspend fun fetchSegmentDetail(id: Long, forceRefresh: Boolean = false): Result<StravaDetailedSegment> =
        Result.failure(IllegalStateException("Strava segments unavailable"))

    suspend fun fetchStarredSegments(forceRefresh: Boolean = false): Result<List<StravaSummarySegment>> =
        Result.success(emptyList())

    suspend fun setSegmentStarred(id: Long, starred: Boolean): Result<StravaDetailedSegment> =
        Result.failure(IllegalStateException("Strava segments unavailable"))

    suspend fun fetchSegmentStreams(id: Long, forceRefresh: Boolean = false): Result<StravaStreamSet> =
        Result.failure(IllegalStateException("Strava streams unavailable"))

    suspend fun fetchSegmentEfforts(segmentId: Long): Result<StravaSegmentEffortsResult> =
        Result.success(StravaSegmentEffortsResult.Success(emptyList()))

    suspend fun fetchEffortStreams(
        effortId: Long,
        segmentId: Long,
        segmentName: String,
        routeId: String? = null,
        routeStartOffsetMeters: Double = 0.0,
        label: String = "Strava Effort"
    ): Result<GhostTrack> =
        Result.failure(IllegalStateException("Strava effort streams unavailable"))

    suspend fun fetchActivitySegmentEfforts(activityId: Long): Result<List<StravaSegmentEffort>> =
        Result.success(emptyList())

    suspend fun fetchAthleteRoutes(forceRefresh: Boolean = false): Result<List<StravaRouteSummary>> =
        Result.success(emptyList())

    suspend fun fetchRouteDetail(id: Long, forceRefresh: Boolean = false): Result<StravaRouteSummary> =
        Result.failure(IllegalStateException("Strava routes unavailable"))

    suspend fun importStravaRoute(id: Long): Result<ImportedStravaRoute> =
        Result.failure(IllegalStateException("Strava route import unavailable"))

    fun clearSegmentCache() {}
}

data class HistoryUiState(
    val rides: List<RideRecord> = emptyList(),
    val customRoutes: List<TrailRoute> = emptyList()
)

interface RideHistoryRepository {
    val state: StateFlow<HistoryUiState>
    fun load()
    fun saveRide(ride: RideRecord): Pair<RideRecord, ByteArray>
    fun updateRide(ride: RideRecord)
    fun deleteRide(id: String)
    fun fitFile(forRide: RideRecord): File?
    fun fitData(forRide: RideRecord): ByteArray
    fun addCustomRoute(route: TrailRoute)
    fun deleteCustomRoute(id: String)
}

/**
 * Snapshot of the expanded multi-slot BLE ecosystem exposed to Compose UI.
 */
data class BleEcosystemUiSnapshot(
    val discoveredSensors: List<DiscoveredSensor> = emptyList(),
    val scanAllBleDevices: Boolean = false,
    val connectedDevices: Map<SensorSlot, ConnectedDeviceInfo> = emptyMap(),
    val slotStates: Map<SensorSlot, SensorConnectionState> = emptyMap(),
    val activeControlProtocol: DeviceProtocolKind? = null,
    val leftRightBalancePercent: Double? = null,
    val hrvRmssdMs: Double? = null,
    val coreTempCelsius: Double? = null,
    val steeringAngleDegrees: Double? = null,
    val virtualGear: Int? = null,
    val fanSpeedPercent: Int = 0,
    val hrmContactDetected: Boolean? = null,
    val powerSourceLabel: String = "None",
    val activeProtocolBadge: String = "",
    val activeRoadSurfacePattern: TacxRoadSurfacePattern = TacxRoadSurfacePattern.off,
    val smo2Percent: Double? = null,
    val radarThreatCount: Int = 0,
    val radarNearestMeters: Int? = null,
    val drivetrainGearLabel: String? = null,
    val tirePressurePSI: Double? = null,
    val supportsRoadFeel: Boolean = false,
    val supportsDownhillDrive: Boolean = false,
    val supportsPhysicalTilt: Boolean = false,
    val activeMinGradePercent: Double = -15.0,
    val activeMaxGradePercent: Double = 20.0,
    val hasAnyPowerSource: Boolean = false
)

/**
 * Snapshot of the BLE Bike Computer Bridge peripheral server exposed to Compose UI.
 */
data class BridgeUiSnapshot(
    val isEnabled: Boolean = false,
    val broadcastName: String = "BayRide Bridge",
    val broadcastHeartRate: Boolean = true,
    val statusLabel: String = "Off",
    val isActive: Boolean = false,
    val subscriberCount: Int = 0,
    val packetsSent: Int = 0,
    val statusMessage: String = "Bridge disabled"
)

data class BayRideUiDependencies(
    val profile: StateFlow<RiderProfile>,
    val updateProfile: (RiderProfile) -> Unit,
    val bundledRoutes: StateFlow<List<TrailRoute>>,
    val allRoutes: StateFlow<List<TrailRoute>>,
    val selectedTab: StateFlow<Int>,
    val setSelectedTab: (Int) -> Unit,
    val bluetooth: BikeBluetoothClient,
    val simulator: BikeSimulatorClient,
    val rideController: RideSessionClient,
    val healthService: HealthConnectClientService,
    val stravaService: StravaClientService,
    val historyStore: RideHistoryRepository,
    val launchRide: (TrailRoute, StructuredWorkout?) -> Unit,
    val importGpxStream: (InputStream, String) -> Result<TrailRoute>,
    val shareFitFile: (File) -> Unit,
    val requestBlePermissions: () -> Unit,
    val launchHealthPermissions: () -> Unit,
    val launchStravaOAuth: () -> Unit,
    val openExternalUrl: (String) -> Unit,
    val world3DController: World3DSessionController,
    val demoHideSimDrawer: Boolean = false,
    val demoCockpitMode: CockpitViewMode? = null,
    val demoWorldCamera: WorldCameraPreset? = null,
    val demoAtmosphere: WorldAtmosphere? = null,
    val demoShowPiP: Boolean? = null,
    val demoPacer: Boolean? = null,
    val bundledSegments: StateFlow<List<RouteSegment>> = MutableStateFlow(emptyList()),
    val segmentsForRoute: (TrailRoute) -> List<RouteSegment> = { emptyList() },
    val launchRideWithGhost: (TrailRoute, StructuredWorkout?, GhostTrack?, List<RouteSegment>) -> Unit = { route, workout, _, _ ->
        launchRide(route, workout)
    },
    val importGhostStream: (InputStream, String) -> Result<GhostTrack> = { _, _ ->
        Result.failure(IllegalStateException("Ghost import unavailable"))
    },
    val shareGhostFile: (GhostTrack) -> Result<Unit> = {
        Result.failure(IllegalStateException("Ghost export unavailable"))
    },
    val openStravaLeaderboard: (Long) -> Unit = { id ->
        openExternalUrl(SegmentEngine.stravaLeaderboardWebUrl(id))
    },
    val demoGhost: String? = null,
    val demoSegment: String? = null,
    val demoPreset: String? = null,
    val demoCameraPreset: String? = null,
    // Expanded BLE ecosystem, simulator presets, Bridge, and FIT course import/export
    val bleEcosystem: StateFlow<BleEcosystemUiSnapshot> = MutableStateFlow(BleEcosystemUiSnapshot()),
    val setScanAllBleDevices: (Boolean) -> Unit = {},
    val connectSensorToSlot: (String, SensorSlot) -> Unit = { id, slot ->
        if (slot == SensorSlot.heartRateMonitor) bluetooth.connectHrm(id) else bluetooth.connectBike(id)
    },
    val disconnectSlot: (SensorSlot) -> Unit = { slot ->
        if (slot == SensorSlot.heartRateMonitor) bluetooth.disconnectHrm() else bluetooth.disconnectBike()
    },
    val disconnectAllSensors: () -> Unit = { bluetooth.disconnectBike(); bluetooth.disconnectHrm() },
    val calibratePowerMeter: () -> Unit = {},
    val setResistanceLevel: (Double) -> Unit = {},
    val setRoadSurface: (TacxRoadSurfacePattern, Int) -> Unit = { _, _ -> },
    val setHeadwindSpeed: (Int) -> Unit = {},
    val setHeadwindMode: (HeadwindControlMode) -> Unit = {},
    val bridgeState: StateFlow<BridgeUiSnapshot> = MutableStateFlow(BridgeUiSnapshot()),
    val setBridgeEnabled: (Boolean) -> Unit = {},
    val setBridgeBroadcastName: (String) -> Unit = {},
    val setBridgeBroadcastHeartRate: (Boolean) -> Unit = {},
    val activeSimulatorPresetId: StateFlow<String> = MutableStateFlow("wahoo_kickr_bike_pro"),
    val setSimulatorPresetId: (String) -> Unit = {},
    val simulatorRoadSurface: StateFlow<TacxRoadSurfacePattern> = MutableStateFlow(TacxRoadSurfacePattern.off),
    val applySimulatorRoadSurface: (TacxRoadSurfacePattern, Int) -> Unit = { _, _ -> },
    val importRouteStream: (InputStream, String) -> Result<TrailRoute> = importGpxStream,
    val exportFitCourse: (TrailRoute) -> Result<Unit> = {
        Result.failure(IllegalStateException("FIT course export unavailable"))
    }
)
