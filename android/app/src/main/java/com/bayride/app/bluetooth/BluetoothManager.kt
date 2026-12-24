package com.bayride.app.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager as AndroidBluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.bayride.app.bluetooth.protocols.AntFecFrame
import com.bayride.app.bluetooth.protocols.AntFecProtocol
import com.bayride.app.bluetooth.protocols.AntFecUuids
import com.bayride.app.bluetooth.protocols.BleStandardHelpers
import com.bayride.app.bluetooth.protocols.Concept2Pm5Protocol
import com.bayride.app.bluetooth.protocols.Concept2Pm5Uuids
import com.bayride.app.bluetooth.protocols.CoreTempProtocol
import com.bayride.app.bluetooth.protocols.CoreTempUuids
import com.bayride.app.bluetooth.protocols.CscKinematicsTracker
import com.bayride.app.bluetooth.protocols.CscProtocol
import com.bayride.app.bluetooth.protocols.CscUuids
import com.bayride.app.bluetooth.protocols.CyclingRadarProtocol
import com.bayride.app.bluetooth.protocols.CyclingRadarUuids
import com.bayride.app.bluetooth.protocols.EchelonProtocol
import com.bayride.app.bluetooth.protocols.EchelonUuids
import com.bayride.app.bluetooth.protocols.ElectronicShiftingProtocol
import com.bayride.app.bluetooth.protocols.ElectronicShiftingUuids
import com.bayride.app.bluetooth.protocols.KeiserM3iProtocol
import com.bayride.app.bluetooth.protocols.MuscleOxygenProtocol
import com.bayride.app.bluetooth.protocols.MuscleOxygenUuids
import com.bayride.app.bluetooth.protocols.SterzoProtocol
import com.bayride.app.bluetooth.protocols.SterzoUuids
import com.bayride.app.bluetooth.protocols.TirePressureProtocol
import com.bayride.app.bluetooth.protocols.WahooHeadwindProtocol
import com.bayride.app.bluetooth.protocols.WahooLegacyProtocol
import com.bayride.app.bluetooth.protocols.WahooLegacyUuids
import com.bayride.app.bluetooth.protocols.ZwiftControllerEvent
import com.bayride.app.bluetooth.protocols.ZwiftControllerProtocol
import com.bayride.app.bluetooth.protocols.ZwiftControllerUuids
import com.bayride.app.contracts.BikeBluetoothClient
import com.bayride.app.contracts.BluetoothUiState
import com.bayride.app.model.BluetoothAvailability
import com.bayride.app.model.ConnectedDeviceInfo
import com.bayride.app.model.DeviceCapabilities
import com.bayride.app.model.DeviceCategory
import com.bayride.app.model.DeviceProtocolKind
import com.bayride.app.model.DiscoveredSensor
import com.bayride.app.model.HeadwindControlMode
import com.bayride.app.model.RecordedDeviceMetadata
import com.bayride.app.model.SensorConnectionState
import com.bayride.app.model.SensorKind
import com.bayride.app.model.SensorSlot
import com.bayride.app.model.TacxRoadSurfacePattern
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.abs

/**
 * Extended multi-slot BLE state exposed alongside [BluetoothUiState] so callers can
 * bind to the full cycling hardware ecosystem without breaking legacy single-slot interfaces.
 */
data class BluetoothEcosystemState(
    val discoveredSensors: List<DiscoveredSensor> = emptyList(),
    val scanAllBleDevices: Boolean = false,
    val connectedDevices: Map<SensorSlot, ConnectedDeviceInfo> = emptyMap(),
    val slotStates: Map<SensorSlot, SensorConnectionState> = emptyMap(),
    val activeControlProtocol: DeviceProtocolKind? = null,
    val wheelCircumferenceMM: Int = 2105,
    val classicTrainerCurveId: String = "generic_fluid",
    val preferPowerMeterSource: Boolean = true,
    val leftRightBalancePercent: Double? = null,
    val hrvRmssdMs: Double? = null,
    val coreTempCelsius: Double? = null,
    val steeringAngleDegrees: Double? = null,
    val virtualGear: Int? = null,
    val fanSpeedPercent: Int = 0,
    val hrmContactDetected: Boolean? = null,
    val powerSourceLabel: String = "None",
    val activeProtocolBadge: String = "OFF",
    val activeRoadSurfacePattern: TacxRoadSurfacePattern = TacxRoadSurfacePattern.off,
    val smo2Percent: Double? = null,
    val radarThreatCount: Int = 0,
    val radarNearestMeters: Int? = null,
    val drivetrainGearLabel: String? = null,
    val tirePressurePSI: Double? = null,
    val supportsRoadFeel: Boolean = false,
    val supportsDownhillDrive: Boolean = false,
    val supportsPhysicalTilt: Boolean = false,
    val activeMinGradePercent: Double = FtmsProtocol.MIN_GRADE_PERCENT,
    val activeMaxGradePercent: Double = FtmsProtocol.MAX_GRADE_PERCENT,
    val hasAnyPowerSource: Boolean = false
)

class BluetoothManager(context: Context) : BikeBluetoothClient {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val androidBtManager: AndroidBluetoothManager? =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? AndroidBluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = androidBtManager?.adapter
    private val bleScanner: BluetoothLeScanner?
        get() = bluetoothAdapter?.bluetoothLeScanner

    private val _state = MutableStateFlow(BluetoothUiState())
    override val state: StateFlow<BluetoothUiState> = _state.asStateFlow()

    private val _ecosystemState = MutableStateFlow(
        BluetoothEcosystemState(
            wheelCircumferenceMM = prefs.getInt(KEY_WHEEL_CIRC_MM, 2105).coerceIn(1000, 3000),
            classicTrainerCurveId = prefs.getString(KEY_CLASSIC_CURVE, "generic_fluid") ?: "generic_fluid",
            preferPowerMeterSource = prefs.getBoolean(KEY_PREFER_PM, true)
        )
    )
    val ecosystemState: StateFlow<BluetoothEcosystemState> = _ecosystemState.asStateFlow()

    // Discovery cache
    private val devicesById = mutableMapOf<String, BluetoothDevice>()
    private val discoveredById = mutableMapOf<String, DiscoveredSensor>()
    private val passiveBroadcastIds = mutableSetOf<String>()

    // Multi-slot connection tracking
    private class SlotContext(
        val slot: SensorSlot,
        val deviceAddress: String,
        val gatt: BluetoothGatt,
        val queue: DeviceGattQueue
    ) {
        var ftmsControlPoint: BluetoothGattCharacteristic? = null
        var cpsControlPoint: BluetoothGattCharacteristic? = null
        var antFecTx: BluetoothGattCharacteristic? = null
        var wahooLegacyControl: BluetoothGattCharacteristic? = null
        var headwindControl: BluetoothGattCharacteristic? = null
        var echelonWrite: BluetoothGattCharacteristic? = null
        var sterzoControl: BluetoothGattCharacteristic? = null
        var zwiftTx: BluetoothGattCharacteristic? = null

        var handshakeStarted: Boolean = false
        var hasReceivedIndoorBikeData: Boolean = false
        var disManufacturer: String? = null
        var disModel: String? = null
        var lastCrankRevs: Int? = null
        var lastCrankEventTime: Int? = null
    }

    private val slotContexts = mutableMapOf<SensorSlot, SlotContext>()
    private val userDisconnectedSlots = mutableSetOf<SensorSlot>()
    private val cscTracker = CscKinematicsTracker(
        wheelCircumferenceMM = prefs.getInt(KEY_WHEEL_CIRC_MM, 2105).coerceIn(1000, 3000)
    )

    // Per-source raw telemetry fed into TelemetryArbitrator
    private var rawTrainerPower: Int? = null
    private var rawTrainerCadence: Double? = null
    private var rawTrainerSpeed: Double? = null
    private var rawTrainerHR: Int? = null
    private var rawTrainerBalance: Double? = null
    private var rawTrainerProtocol: DeviceProtocolKind? = null

    private var rawPmPower: Int? = null
    private var rawPmCadence: Double? = null
    private var rawPmBalance: Double? = null

    private var rawCscSpeed: Double? = null
    private var rawCscCadence: Double? = null

    private var rawHrmBpm: Int? = null
    private var rawHrmRmssd: Double? = null
    private var rawHrmContact: Boolean? = null

    private var rawCoreTemp: Double? = null
    private var rawSteeringAngle: Double? = null
    private var rawVirtualGear: Int? = null
    private var rawSmo2: Double? = null
    private var rawRadarThreatCount: Int = 0
    private var rawRadarNearestMeters: Int? = null
    private var rawDrivetrainGearLabel: String? = null
    private var rawTirePressurePSI: Double? = null
    private var activeHeadwindPercent: Int = 0
    private var lastHeadwindSentPercent: Int = -1
    private var lastHeadwindModeSent: HeadwindControlMode? = null
    private var activeRoadSurfacePattern: TacxRoadSurfacePattern = TacxRoadSurfacePattern.off

    private var isScanningInternal: Boolean = false
    private var receiverRegistered: Boolean = false
    private var connectedDevicesMap = mutableMapOf<SensorSlot, ConnectedDeviceInfo>()
    private var slotStatesMap = mutableMapOf<SensorSlot, SensorConnectionState>()

    private val adapterStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
            scope.launch {
                when (btState) {
                    BluetoothAdapter.STATE_ON -> {
                        refreshAvailability()
                        attemptAutoReconnectIfAvailable()
                    }
                    BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> {
                        isScanningInternal = false
                        _state.update {
                            it.copy(
                                availability = BluetoothAvailability.PoweredOff,
                                isScanning = false
                            )
                        }
                    }
                }
            }
        }
    }

    init {
        registerAdapterStateReceiver()
        refreshAvailability()
    }

    // MARK: - Permissions & Availability

    fun hasScanPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            isPermissionGranted(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            isPermissionGranted(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasConnectPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            isPermissionGranted(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true
        }

    fun hasRequiredPermissions(): Boolean = hasScanPermission() && hasConnectPermission()

    fun refreshAvailability() {
        val adapter = bluetoothAdapter
        val availability = when {
            adapter == null -> BluetoothAvailability.Unsupported
            !hasRequiredPermissions() -> BluetoothAvailability.Unauthorized
            !isAdapterEnabledSafe(adapter) -> BluetoothAvailability.PoweredOff
            else -> BluetoothAvailability.PoweredOn
        }
        _state.update { it.copy(availability = availability) }
        if (availability == BluetoothAvailability.PoweredOn) {
            attemptAutoReconnectIfAvailable()
        }
    }

    private fun isPermissionGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private fun isAdapterEnabledSafe(adapter: BluetoothAdapter): Boolean =
        try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            false
        }

    private fun registerAdapterStateReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        try {
            ContextCompat.registerReceiver(
                appContext,
                adapterStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        } catch (_: IllegalArgumentException) {
            receiverRegistered = false
        }
    }

    // MARK: - Configuration API

    fun setScanAllBleDevices(enabled: Boolean) {
        _ecosystemState.update { it.copy(scanAllBleDevices = enabled) }
        if (isScanningInternal) {
            startScanning()
        }
    }

    fun setWheelCircumferenceMM(mm: Int) {
        val clamped = mm.coerceIn(1000, 3000)
        prefs.edit().putInt(KEY_WHEEL_CIRC_MM, clamped).apply()
        cscTracker.wheelCircumferenceMM = clamped
        _ecosystemState.update { it.copy(wheelCircumferenceMM = clamped) }
    }

    fun setClassicTrainerCurveId(curveId: String) {
        prefs.edit().putString(KEY_CLASSIC_CURVE, curveId).apply()
        _ecosystemState.update { it.copy(classicTrainerCurveId = curveId) }
        recomputeArbitratedTelemetry()
    }

    fun setPreferPowerMeterSource(prefer: Boolean) {
        prefs.edit().putBoolean(KEY_PREFER_PM, prefer).apply()
        _ecosystemState.update { it.copy(preferPowerMeterSource = prefer) }
        recomputeArbitratedTelemetry()
    }

    fun primaryDeviceInfo(): ConnectedDeviceInfo? =
        TelemetryArbitrator.selectPrimaryDevice(
            connectedDevicesMap,
            _ecosystemState.value.preferPowerMeterSource
        )

    fun recordedDevicesMetadata(): List<RecordedDeviceMetadata> =
        TelemetryArbitrator.buildRecordedMetadata(connectedDevicesMap)

    // MARK: - Scanning

    override fun startScanning() {
        refreshAvailability()
        if (_state.value.availability != BluetoothAvailability.PoweredOn) {
            val message = when (_state.value.availability) {
                BluetoothAvailability.Unauthorized -> "Bluetooth permissions required."
                BluetoothAvailability.Unsupported -> "Bluetooth LE is not supported."
                else -> "Bluetooth is not powered on."
            }
            _state.update { it.copy(lastControlMessage = message, isScanning = false) }
            return
        }
        if (!hasScanPermission()) {
            _state.update {
                it.copy(
                    availability = BluetoothAvailability.Unauthorized,
                    isScanning = false,
                    lastControlMessage = "Bluetooth scan permission required."
                )
            }
            return
        }
        val scanner = bleScanner ?: run {
            _state.update {
                it.copy(isScanning = false, lastControlMessage = "BLE scanner unavailable.")
            }
            return
        }

        if (isScanningInternal) {
            stopScanning()
        }

        discoveredById.clear()
        passiveBroadcastIds.clear()
        _state.update {
            it.copy(
                isScanning = true,
                discoveredBikes = emptyList(),
                discoveredHrms = emptyList()
            )
        }
        _ecosystemState.update { it.copy(discoveredSensors = emptyList()) }
        isScanningInternal = true

        val filters = if (_ecosystemState.value.scanAllBleDevices) {
            emptyList()
        } else {
            listOf(
                FtmsUuids.FTMS_SERVICE,
                AntFecUuids.SERVICE,
                FtmsUuids.CPS_SERVICE,
                CscUuids.SERVICE,
                HrmUuids.HEART_RATE_SERVICE,
                Concept2Pm5Uuids.SERVICE,
                WahooLegacyUuids.HEADWIND_SERVICE,
                SterzoUuids.SERVICE,
                ZwiftControllerUuids.SERVICE,
                CoreTempUuids.HEALTH_THERMOMETER_SERVICE,
                CoreTempUuids.CORE_VENDOR_SERVICE,
                EchelonUuids.SERVICE,
                ElectronicShiftingUuids.SHIMANO_DI2_SERVICE,
                CyclingRadarUuids.SERVICE,
                MuscleOxygenUuids.MOXY_SERVICE
            ).map { ScanFilter.Builder().setServiceUuid(ParcelUuid(it)).build() }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        startLeScanGuarded(scanner, filters, settings)
        attemptAutoReconnectIfAvailable()
    }

    @SuppressLint("MissingPermission")
    private fun startLeScanGuarded(
        scanner: BluetoothLeScanner,
        filters: List<ScanFilter>,
        settings: ScanSettings
    ) {
        if (!hasScanPermission()) return
        try {
            if (filters.isEmpty()) {
                scanner.startScan(null, settings, scanCallback)
            } else {
                scanner.startScan(filters, settings, scanCallback)
            }
        } catch (_: SecurityException) {
            isScanningInternal = false
            _state.update {
                it.copy(
                    availability = BluetoothAvailability.Unauthorized,
                    isScanning = false,
                    lastControlMessage = "Bluetooth scan permission denied."
                )
            }
        } catch (e: IllegalStateException) {
            isScanningInternal = false
            _state.update {
                it.copy(
                    isScanning = false,
                    lastControlMessage = e.message ?: "Unable to start BLE scan."
                )
            }
        }
    }

    override fun stopScanning() {
        if (!isScanningInternal) return
        isScanningInternal = false
        _state.update { it.copy(isScanning = false) }
        val scanner = bleScanner ?: return
        stopLeScanGuarded(scanner)
    }

    @SuppressLint("MissingPermission")
    private fun stopLeScanGuarded(scanner: BluetoothLeScanner) {
        if (!hasScanPermission()) return
        try {
            scanner.stopScan(scanCallback)
        } catch (_: SecurityException) {
            // Ignored
        } catch (_: IllegalStateException) {
            // Adapter off
        }
    }

    // MARK: - Multi-Slot Connect / Disconnect

    fun connect(sensorId: String, slot: SensorSlot) {
        if (!hasConnectPermission()) {
            updateSlotState(slot, SensorConnectionState.Failed("Bluetooth permission required"))
            _state.update { it.copy(availability = BluetoothAvailability.Unauthorized) }
            return
        }

        // Passive Keiser M3i broadcast needs no GATT connection
        if (passiveBroadcastIds.contains(sensorId)) {
            val discovered = discoveredById[sensorId]
            val profile = discovered?.matchedProfileId?.let { DeviceCatalog.profile(it) }
                ?: DeviceCatalog.profile("keiser_m3i")
            val info = ConnectedDeviceInfo(
                id = sensorId,
                name = discovered?.name ?: "Keiser M3i",
                category = DeviceCategory.smartBike,
                slot = slot,
                protocolUsed = DeviceProtocolKind.keiserBroadcast,
                brand = profile?.brand ?: "Keiser",
                model = profile?.modelName ?: "M3i",
                rssi = discovered?.rssi ?: -60,
                capabilities = profile?.capabilities ?: DeviceCapabilities(supportsPower = true, supportsCadence = true),
                fitManufacturerID = profile?.fitManufacturerID ?: 255
            )
            connectedDevicesMap[slot] = info
            updateSlotState(slot, SensorConnectionState.Ready)
            saveSlotAddress(slot, sensorId)
            syncConnectedStateViews()
            _state.update { it.copy(lastControlMessage = "Listening to ${info.name} broadcast") }
            return
        }

        val device = devicesById[sensorId] ?: getRemoteDeviceSafe(sensorId) ?: return
        devicesById[sensorId] = device

        disconnectInternal(slot, markUserInitiated = false)
        userDisconnectedSlots.remove(slot)
        saveSlotAddress(slot, sensorId)

        val discovered = discoveredById[sensorId]
        val displayName = discovered?.name ?: safeDeviceName(device) ?: slot.displayName
        val matched = discovered?.matchedProfileId?.let { DeviceCatalog.profile(it) }
            ?: DeviceCatalog.match(name = displayName)

        val initialInfo = ConnectedDeviceInfo(
            id = sensorId,
            name = displayName,
            category = discovered?.category ?: matched?.category ?: defaultCategoryForSlot(slot),
            slot = slot,
            protocolUsed = discovered?.advertisedProtocols?.firstOrNull()
                ?: matched?.supportedProtocols?.firstOrNull()
                ?: defaultProtocolForSlot(slot),
            brand = matched?.brand,
            model = matched?.modelName,
            rssi = discovered?.rssi ?: -60,
            capabilities = matched?.capabilities ?: DeviceCapabilities(),
            fitManufacturerID = matched?.fitManufacturerID
        )
        connectedDevicesMap[slot] = initialInfo
        updateSlotState(slot, SensorConnectionState.Connecting)
        syncConnectedStateViews()

        val queue = DeviceGattQueue()
        val gatt = connectGattGuarded(device, createGattCallback(slot))
        if (gatt == null) {
            connectedDevicesMap.remove(slot)
            updateSlotState(slot, SensorConnectionState.Failed("Failed to open GATT connection"))
            syncConnectedStateViews()
            return
        }
        slotContexts[slot] = SlotContext(
            slot = slot,
            deviceAddress = sensorId,
            gatt = gatt,
            queue = queue
        )
    }

    fun disconnect(slot: SensorSlot) {
        disconnectInternal(slot, markUserInitiated = true)
    }

    fun disconnectAll() {
        for (slot in SensorSlot.entries) {
            disconnectInternal(slot, markUserInitiated = true)
        }
    }

    private fun disconnectInternal(slot: SensorSlot, markUserInitiated: Boolean) {
        if (markUserInitiated) {
            userDisconnectedSlots.add(slot)
        }
        val ctx = slotContexts.remove(slot)
        ctx?.queue?.clear()
        ctx?.gatt?.let { closeGattGuarded(it) }
        connectedDevicesMap.remove(slot)
        updateSlotState(slot, SensorConnectionState.Disconnected)
        clearTelemetryForSlot(slot)
        syncConnectedStateViews()
        recomputeArbitratedTelemetry()
    }

    private fun clearTelemetryForSlot(slot: SensorSlot) {
        when (slot) {
            SensorSlot.controllableTrainer -> {
                rawTrainerPower = null
                rawTrainerCadence = null
                rawTrainerSpeed = null
                rawTrainerHR = null
                rawTrainerBalance = null
                rawTrainerProtocol = null
                activeRoadSurfacePattern = TacxRoadSurfacePattern.off
            }
            SensorSlot.powerMeter -> {
                rawPmPower = null
                rawPmCadence = null
                rawPmBalance = null
            }
            SensorSlot.speedSensor -> {
                rawCscSpeed = null
                cscTracker.reset()
            }
            SensorSlot.cadenceSensor -> {
                rawCscCadence = null
            }
            SensorSlot.heartRateMonitor -> {
                rawHrmBpm = null
                rawHrmRmssd = null
                rawHrmContact = null
            }
            SensorSlot.accessory -> {
                rawCoreTemp = null
                rawSteeringAngle = null
                rawSmo2 = null
                rawRadarThreatCount = 0
                rawRadarNearestMeters = null
                rawDrivetrainGearLabel = null
                rawTirePressurePSI = null
                activeHeadwindPercent = 0
                lastHeadwindSentPercent = -1
                lastHeadwindModeSent = null
            }
            SensorSlot.bikeComputer -> Unit
        }
    }

    // Legacy single-device wrappers
    override fun connectBike(id: String) = connect(id, SensorSlot.controllableTrainer)
    override fun disconnectBike() = disconnect(SensorSlot.controllableTrainer)
    override fun connectHrm(id: String) = connect(id, SensorSlot.heartRateMonitor)
    override fun disconnectHrm() = disconnect(SensorSlot.heartRateMonitor)

    fun cleanup() {
        stopScanning()
        for (slot in SensorSlot.entries) {
            disconnectInternal(slot, markUserInitiated = false)
        }
        if (receiverRegistered) {
            try {
                appContext.unregisterReceiver(adapterStateReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered
            }
            receiverRegistered = false
        }
        scope.cancel()
    }

    // MARK: - Trainer Control Commands (FTMS > ANT+ FE-C > Wahoo Legacy)

    override fun setSimulationParameters(
        gradePercent: Double,
        crr: Double,
        windSpeedMPS: Double,
        cw: Double
    ) {
        val eco = _ecosystemState.value
        val minG = eco.activeMinGradePercent
        val maxG = eco.activeMaxGradePercent
        val clamped = gradePercent.coerceIn(minOf(minG, maxG), maxOf(minG, maxG))
        _state.update {
            it.copy(
                lastGradeCommandPercent = clamped,
                lastTargetPowerWatts = null
            )
        }
        val ctx = slotContexts[SensorSlot.controllableTrainer] ?: return
        when {
            ctx.ftmsControlPoint != null -> {
                val payload = FtmsProtocol.setIndoorBikeSimulation(
                    windSpeedMPS = windSpeedMPS,
                    gradePercent = clamped,
                    crr = crr,
                    cw = cw,
                    minGrade = minG,
                    maxGrade = maxG
                )
                enqueueWrite(ctx, ctx.ftmsControlPoint!!, payload, isControlPoint = true, coalesceOpCode = 0x11)
            }
            ctx.antFecTx != null -> {
                val frame = AntFecProtocol.encodeTrackResistance(gradePercent = clamped, crr = crr)
                enqueueWrite(ctx, ctx.antFecTx!!, frame, isControlPoint = false, coalesceOpCode = 0x33)
            }
            ctx.wahooLegacyControl != null -> {
                val cmd = WahooLegacyProtocol.setGrade(clamped)
                enqueueWrite(ctx, ctx.wahooLegacyControl!!, cmd, isControlPoint = false, coalesceOpCode = 0x46)
            }
        }
    }

    override fun setTargetPower(watts: Int) {
        val clamped = watts.coerceIn(0, 2500)
        _state.update {
            it.copy(
                lastTargetPowerWatts = clamped,
                lastGradeCommandPercent = 0.0
            )
        }
        val ctx = slotContexts[SensorSlot.controllableTrainer] ?: return
        when {
            ctx.ftmsControlPoint != null -> {
                enqueueWrite(ctx, ctx.ftmsControlPoint!!, FtmsProtocol.setTargetPower(clamped), isControlPoint = true, coalesceOpCode = 0x05)
            }
            ctx.antFecTx != null -> {
                enqueueWrite(ctx, ctx.antFecTx!!, AntFecProtocol.encodeTargetPower(clamped), isControlPoint = false, coalesceOpCode = 0x31)
            }
            ctx.wahooLegacyControl != null -> {
                enqueueWrite(ctx, ctx.wahooLegacyControl!!, WahooLegacyProtocol.setErgMode(clamped), isControlPoint = false, coalesceOpCode = 0x42)
            }
        }
    }

    fun setResistanceLevel(level: Double) {
        val clamped = level.coerceIn(0.0, 100.0)
        val ctx = slotContexts[SensorSlot.controllableTrainer] ?: return
        when {
            ctx.ftmsControlPoint != null -> {
                enqueueWrite(
                    ctx,
                    ctx.ftmsControlPoint!!,
                    FtmsProtocol.setTargetResistanceLevel(clamped),
                    isControlPoint = true,
                    coalesceOpCode = 0x04
                )
            }
            ctx.antFecTx != null -> {
                enqueueWrite(
                    ctx,
                    ctx.antFecTx!!,
                    AntFecProtocol.encodeBasicResistance(clamped),
                    isControlPoint = false,
                    coalesceOpCode = 0x30
                )
            }
            ctx.wahooLegacyControl != null -> {
                enqueueWrite(
                    ctx,
                    ctx.wahooLegacyControl!!,
                    WahooLegacyProtocol.setResistance(clamped),
                    isControlPoint = false,
                    coalesceOpCode = 0x40
                )
            }
        }
    }

    override fun sendStartOrResume() {
        val ctx = slotContexts[SensorSlot.controllableTrainer] ?: return
        ctx.ftmsControlPoint?.let {
            enqueueWrite(ctx, it, FtmsProtocol.startOrResume(), isControlPoint = true)
        }
    }

    override fun sendPause() {
        val ctx = slotContexts[SensorSlot.controllableTrainer] ?: return
        ctx.ftmsControlPoint?.let {
            enqueueWrite(ctx, it, FtmsProtocol.stopOrPause(pause = true), isControlPoint = true)
        }
    }

    /** Sends Garmin Tacx NEO Road Feel surface simulation command (ANT+ FE-C Page 252). */
    fun setRoadSurface(pattern: TacxRoadSurfacePattern, intensityPercent: Int) {
        val clamped = intensityPercent.coerceIn(0, 100)
        val effectivePattern = if (clamped == 0) TacxRoadSurfacePattern.off else pattern
        activeRoadSurfacePattern = effectivePattern
        _ecosystemState.update { it.copy(activeRoadSurfacePattern = effectivePattern) }

        val ctx = slotContexts[SensorSlot.controllableTrainer] ?: return
        val tx = ctx.antFecTx ?: return
        val frame = AntFecProtocol.encodeTacxRoadSurface(effectivePattern.code, clamped)
        enqueueWrite(ctx, tx, frame, isControlPoint = false, coalesceOpCode = 0xFC)
        _state.update {
            it.copy(lastControlMessage = "Road Feel: ${effectivePattern.displayName} ($clamped%)")
        }
    }

    /** Synchronizes rider/bike mass & wheel circumference across FTMS, ANT+ FE-C (Page 55), and Wahoo Legacy. */
    fun syncUserConfiguration(riderWeightKg: Double, bikeWeightKg: Double, wheelCircumferenceMM: Int) {
        setWheelCircumferenceMM(wheelCircumferenceMM)
        val ctx = slotContexts[SensorSlot.controllableTrainer] ?: return
        ctx.ftmsControlPoint?.let {
            enqueueWrite(ctx, it, FtmsProtocol.setWheelCircumference(wheelCircumferenceMM), isControlPoint = true)
        }
        ctx.antFecTx?.let {
            val wheelDiaMeters = wheelCircumferenceMM / 1000.0 / Math.PI
            val frame = AntFecProtocol.encodeUserConfiguration(riderWeightKg, bikeWeightKg, wheelDiaMeters)
            enqueueWrite(ctx, it, frame, isControlPoint = false)
        }
        ctx.wahooLegacyControl?.let {
            enqueueWrite(ctx, it, WahooLegacyProtocol.setWheelCircumference(wheelCircumferenceMM), isControlPoint = false)
        }
    }

    /** Triggers zero-offset calibration (CPS 0x2A66) on power meter or spin-down (FTMS 0x13) on trainer. */
    fun calibratePowerMeter() {
        val pmCtx = slotContexts[SensorSlot.powerMeter]
        if (pmCtx?.cpsControlPoint != null) {
            enqueueWrite(pmCtx, pmCtx.cpsControlPoint!!, FtmsProtocol.requestCpsZeroOffsetCalibration(), isControlPoint = false)
            _state.update { it.copy(lastControlMessage = "Requesting power meter zero-offset…") }
            return
        }
        val trainerCtx = slotContexts[SensorSlot.controllableTrainer]
        if (trainerCtx?.ftmsControlPoint != null) {
            enqueueWrite(trainerCtx, trainerCtx.ftmsControlPoint!!, FtmsProtocol.startSpinDown(), isControlPoint = true)
            _state.update { it.copy(lastControlMessage = "Starting trainer spin-down calibration…") }
            return
        }
        _state.update { it.copy(lastControlMessage = "No calibratable sensor connected") }
    }

    // MARK: - Wahoo Headwind Smart Fan Control

    fun setHeadwindSpeed(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        activeHeadwindPercent = clamped
        _ecosystemState.update { it.copy(fanSpeedPercent = clamped) }
        val ctx = findHeadwindContext() ?: return
        val char = ctx.headwindControl ?: return
        val payload = if (clamped == 0) WahooHeadwindProtocol.setOff() else WahooHeadwindProtocol.setManualSpeed(clamped)
        enqueueWrite(ctx, char, payload, isControlPoint = false, coalesceOpCode = 0x02)
        lastHeadwindSentPercent = clamped
        lastHeadwindModeSent = HeadwindControlMode.manual
    }

    fun updateHeadwindFromTelemetry(
        heartRateBPM: Int?,
        maxHR: Int,
        speedKMH: Double,
        mode: HeadwindControlMode
    ) {
        val ctx = findHeadwindContext() ?: return
        val char = ctx.headwindControl ?: return
        when (mode) {
            HeadwindControlMode.off -> {
                if (lastHeadwindModeSent != mode || lastHeadwindSentPercent != 0) {
                    enqueueWrite(ctx, char, WahooHeadwindProtocol.setOff(), isControlPoint = false, coalesceOpCode = 0x02)
                    lastHeadwindModeSent = mode
                    lastHeadwindSentPercent = 0
                    activeHeadwindPercent = 0
                    _ecosystemState.update { it.copy(fanSpeedPercent = 0) }
                }
            }
            HeadwindControlMode.heartRate -> {
                if (lastHeadwindModeSent != mode) {
                    enqueueWrite(ctx, char, WahooHeadwindProtocol.setHeartRateMode(), isControlPoint = false)
                    lastHeadwindModeSent = mode
                }
                val recommended = WahooHeadwindProtocol.recommendedFanPercent(heartRateBPM, maxHR, speedKMH, "heartRate")
                activeHeadwindPercent = recommended
                _ecosystemState.update { it.copy(fanSpeedPercent = recommended) }
            }
            HeadwindControlMode.speed -> {
                if (lastHeadwindModeSent != mode) {
                    enqueueWrite(ctx, char, WahooHeadwindProtocol.setSpeedMode(), isControlPoint = false)
                    lastHeadwindModeSent = mode
                }
                val recommended = WahooHeadwindProtocol.recommendedFanPercent(heartRateBPM, maxHR, speedKMH, "speed")
                activeHeadwindPercent = recommended
                _ecosystemState.update { it.copy(fanSpeedPercent = recommended) }
            }
            HeadwindControlMode.manual -> {
                val recommended = if (activeHeadwindPercent > 0) activeHeadwindPercent else 50
                if (lastHeadwindModeSent != mode || abs(recommended - lastHeadwindSentPercent) >= 3) {
                    enqueueWrite(ctx, char, WahooHeadwindProtocol.setManualSpeed(recommended), isControlPoint = false, coalesceOpCode = 0x02)
                    lastHeadwindModeSent = mode
                    lastHeadwindSentPercent = recommended
                }
            }
        }
    }

    private fun findHeadwindContext(): SlotContext? =
        slotContexts.values.firstOrNull { it.headwindControl != null }

    // MARK: - BLE Scan Callback & Discovery Helpers

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val scanRecord = result.scanRecord
            val serviceUuids = scanRecord?.serviceUuids?.map { it.uuid }.orEmpty()
            val advName = scanRecord?.deviceName
            val rssi = result.rssi
            val keiserRaw = scanRecord?.getManufacturerSpecificData(KeiserM3iProtocol.MANUFACTURER_COMPANY_ID)
            val companyId = if (keiserRaw != null) KeiserM3iProtocol.MANUFACTURER_COMPANY_ID else null

            scope.launch {
                val resolvedName = advName?.takeIf { it.isNotBlank() }
                    ?: safeDeviceName(device)?.takeIf { it.isNotBlank() }
                    ?: if (companyId == KeiserM3iProtocol.MANUFACTURER_COMPANY_ID) "Keiser M3i" else "BLE Device"
                devicesById[device.address] = device

                // Live passive Keiser M3i broadcast ingestion
                if (keiserRaw != null) {
                    passiveBroadcastIds.add(device.address)
                    KeiserM3iProtocol.parseManufacturerData(keiserRaw)?.let { parsed ->
                        if (connectedDevicesMap[SensorSlot.controllableTrainer]?.id == device.address) {
                            rawTrainerPower = parsed.powerWatts
                            rawTrainerCadence = parsed.cadenceRPM
                            rawTrainerHR = parsed.heartRateBPM
                            rawTrainerProtocol = DeviceProtocolKind.keiserBroadcast
                            parsed.gear?.let { rawVirtualGear = it }
                            recomputeArbitratedTelemetry()
                        }
                    }
                }

                val matched = DeviceCatalog.match(
                    name = resolvedName,
                    advertisedServiceUuids = serviceUuids,
                    manufacturerCompanyId = companyId
                )
                val category = matched?.category ?: DeviceCatalog.inferCategory(
                    name = resolvedName,
                    advertisedServiceUuids = serviceUuids,
                    manufacturerCompanyId = companyId
                )
                val protocols = inferProtocols(serviceUuids, matched, companyId)
                val suggestedSlots = inferSuggestedSlots(category, protocols, serviceUuids)
                val sensorKind = kindForCategory(category)

                val sensor = DiscoveredSensor(
                    id = device.address,
                    name = resolvedName,
                    kind = sensorKind,
                    rssi = rssi,
                    category = category,
                    matchedProfileId = matched?.id,
                    brand = matched?.brand,
                    advertisedProtocols = protocols,
                    isPassiveBroadcast = companyId == KeiserM3iProtocol.MANUFACTURER_COMPANY_ID,
                    suggestedSlots = suggestedSlots
                )
                registerDiscovered(sensor)
                maybeAutoConnect(device.address, suggestedSlots)
            }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            for (result in results) {
                onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, result)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            scope.launch {
                isScanningInternal = false
                _state.update {
                    it.copy(
                        isScanning = false,
                        lastControlMessage = "BLE scan failed (code $errorCode)"
                    )
                }
            }
        }
    }

    private fun inferProtocols(
        serviceUuids: List<UUID>,
        matched: com.bayride.app.model.DeviceProfile?,
        companyId: Int?
    ): List<DeviceProtocolKind> {
        val set = linkedSetOf<DeviceProtocolKind>()
        if (companyId == KeiserM3iProtocol.MANUFACTURER_COMPANY_ID) set.add(DeviceProtocolKind.keiserBroadcast)
        if (serviceUuids.contains(FtmsUuids.FTMS_SERVICE)) set.add(DeviceProtocolKind.ftms)
        if (serviceUuids.contains(AntFecUuids.SERVICE)) set.add(DeviceProtocolKind.antFEC)
        if (serviceUuids.contains(FtmsUuids.CPS_SERVICE)) set.add(DeviceProtocolKind.cps)
        if (serviceUuids.contains(CscUuids.SERVICE)) set.add(DeviceProtocolKind.csc)
        if (serviceUuids.contains(HrmUuids.HEART_RATE_SERVICE)) set.add(DeviceProtocolKind.hrm)
        if (serviceUuids.contains(Concept2Pm5Uuids.SERVICE)) set.add(DeviceProtocolKind.concept2PM5)
        if (serviceUuids.contains(WahooLegacyUuids.HEADWIND_SERVICE)) set.add(DeviceProtocolKind.headwind)
        if (serviceUuids.contains(SterzoUuids.SERVICE)) set.add(DeviceProtocolKind.sterzoSteering)
        if (serviceUuids.contains(ZwiftControllerUuids.SERVICE)) set.add(DeviceProtocolKind.zwiftController)
        if (serviceUuids.contains(CoreTempUuids.HEALTH_THERMOMETER_SERVICE) ||
            serviceUuids.contains(CoreTempUuids.CORE_VENDOR_SERVICE)
        ) {
            set.add(DeviceProtocolKind.coreTemp)
        }
        if (serviceUuids.contains(EchelonUuids.SERVICE)) set.add(DeviceProtocolKind.echelonBLE)
        if (serviceUuids.contains(ElectronicShiftingUuids.SHIMANO_DI2_SERVICE)) set.add(DeviceProtocolKind.electronicShifting)
        if (serviceUuids.contains(CyclingRadarUuids.SERVICE)) set.add(DeviceProtocolKind.cyclingRadar)
        if (serviceUuids.contains(MuscleOxygenUuids.MOXY_SERVICE)) set.add(DeviceProtocolKind.muscleOxygen)
        if (set.isEmpty() && matched != null) {
            set.addAll(matched.supportedProtocols)
        }
        return set.toList()
    }

    private fun inferSuggestedSlots(
        category: DeviceCategory,
        protocols: List<DeviceProtocolKind>,
        serviceUuids: List<UUID>
    ): List<SensorSlot> = when (category) {
        DeviceCategory.smartBike, DeviceCategory.smartTrainer, DeviceCategory.classicTrainer -> {
            val out = mutableListOf(SensorSlot.controllableTrainer)
            if (protocols.contains(DeviceProtocolKind.cps) || serviceUuids.contains(FtmsUuids.CPS_SERVICE)) {
                out.add(SensorSlot.powerMeter)
            }
            out
        }
        DeviceCategory.powerMeter -> listOf(SensorSlot.powerMeter, SensorSlot.cadenceSensor)
        DeviceCategory.speedCadence -> listOf(SensorSlot.speedSensor, SensorSlot.cadenceSensor)
        DeviceCategory.heartRateMonitor -> listOf(SensorSlot.heartRateMonitor)
        DeviceCategory.bikeComputer -> listOf(SensorSlot.bikeComputer)
        DeviceCategory.accessory -> listOf(SensorSlot.accessory)
    }

    private fun kindForCategory(category: DeviceCategory): SensorKind = when (category) {
        DeviceCategory.smartBike -> SensorKind.SMART_BIKE
        DeviceCategory.smartTrainer, DeviceCategory.classicTrainer -> SensorKind.SMART_TRAINER
        DeviceCategory.powerMeter -> SensorKind.POWER_METER
        DeviceCategory.speedCadence -> SensorKind.SPEED_CADENCE
        DeviceCategory.heartRateMonitor -> SensorKind.HEART_RATE_MONITOR
        DeviceCategory.bikeComputer -> SensorKind.BIKE_COMPUTER
        DeviceCategory.accessory -> SensorKind.ACCESSORY
    }

    private fun defaultCategoryForSlot(slot: SensorSlot): DeviceCategory = when (slot) {
        SensorSlot.controllableTrainer -> DeviceCategory.smartTrainer
        SensorSlot.powerMeter -> DeviceCategory.powerMeter
        SensorSlot.cadenceSensor, SensorSlot.speedSensor -> DeviceCategory.speedCadence
        SensorSlot.heartRateMonitor -> DeviceCategory.heartRateMonitor
        SensorSlot.bikeComputer -> DeviceCategory.bikeComputer
        SensorSlot.accessory -> DeviceCategory.accessory
    }

    private fun defaultProtocolForSlot(slot: SensorSlot): DeviceProtocolKind = when (slot) {
        SensorSlot.controllableTrainer -> DeviceProtocolKind.ftms
        SensorSlot.powerMeter -> DeviceProtocolKind.cps
        SensorSlot.cadenceSensor, SensorSlot.speedSensor -> DeviceProtocolKind.csc
        SensorSlot.heartRateMonitor -> DeviceProtocolKind.hrm
        SensorSlot.bikeComputer -> DeviceProtocolKind.bleBridgePeripheral
        SensorSlot.accessory -> DeviceProtocolKind.headwind
    }

    private fun registerDiscovered(sensor: DiscoveredSensor) {
        val existing = discoveredById[sensor.id]
        val merged = if (existing != null) {
            val bestName = if (existing.name == "BLE Device" && sensor.name != "BLE Device") sensor.name else existing.name
            sensor.copy(
                name = bestName,
                matchedProfileId = sensor.matchedProfileId ?: existing.matchedProfileId,
                brand = sensor.brand ?: existing.brand,
                advertisedProtocols = (existing.advertisedProtocols + sensor.advertisedProtocols).distinct()
            )
        } else {
            sensor
        }
        discoveredById[merged.id] = merged

        val sortedAll = discoveredById.values.sortedWith(
            compareByDescending<DiscoveredSensor> { it.name.contains("KICKR", ignoreCase = true) || it.name.contains("NEO", ignoreCase = true) }
                .thenByDescending { it.matchedProfileId != null }
                .thenByDescending { it.rssi }
        )
        val bikes = sortedAll.filter {
            it.category == DeviceCategory.smartBike ||
                it.category == DeviceCategory.smartTrainer ||
                it.category == DeviceCategory.classicTrainer ||
                it.category == DeviceCategory.powerMeter
        }
        val hrms = sortedAll.filter { it.category == DeviceCategory.heartRateMonitor }

        _ecosystemState.update { it.copy(discoveredSensors = sortedAll) }
        _state.update {
            it.copy(
                discoveredBikes = bikes,
                discoveredHrms = hrms
            )
        }
    }

    private fun attemptAutoReconnectIfAvailable() {
        if (!hasConnectPermission()) return
        val adapter = bluetoothAdapter ?: return
        if (!isAdapterEnabledSafe(adapter)) return
        for (slot in SensorSlot.entries) {
            if (slotContexts.containsKey(slot) || connectedDevicesMap.containsKey(slot)) continue
            val savedAddr = loadSlotAddress(slot) ?: continue
            val device = getRemoteDeviceSafe(savedAddr) ?: continue
            devicesById[savedAddr] = device
            if (!discoveredById.containsKey(savedAddr)) {
                val displayName = safeDeviceName(device) ?: slot.displayName
                val matched = DeviceCatalog.match(name = displayName)
                registerDiscovered(
                    DiscoveredSensor(
                        id = savedAddr,
                        name = displayName,
                        kind = kindForCategory(matched?.category ?: defaultCategoryForSlot(slot)),
                        rssi = -60,
                        category = matched?.category ?: defaultCategoryForSlot(slot),
                        matchedProfileId = matched?.id,
                        brand = matched?.brand,
                        advertisedProtocols = matched?.supportedProtocols ?: listOf(defaultProtocolForSlot(slot)),
                        suggestedSlots = listOf(slot)
                    )
                )
            }
        }
    }

    private fun maybeAutoConnect(address: String, suggestedSlots: List<SensorSlot>) {
        if (!hasConnectPermission()) return
        for (slot in suggestedSlots) {
            if (userDisconnectedSlots.contains(slot)) continue
            if (slotContexts.containsKey(slot) || connectedDevicesMap.containsKey(slot)) continue
            val saved = loadSlotAddress(slot)
            if (saved != null && saved == address) {
                connect(address, slot)
            }
        }
    }

    // MARK: - GATT Callbacks

    private fun createGattCallback(slot: SensorSlot): BluetoothGattCallback =
        object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                scope.launch {
                    val ctx = slotContexts[slot]
                    if (ctx == null || ctx.gatt !== gatt) {
                        closeGattGuarded(gatt)
                        return@launch
                    }
                    when (newState) {
                        BluetoothProfile.STATE_CONNECTED -> {
                            if (status == BluetoothGatt.GATT_SUCCESS) {
                                updateSlotState(slot, SensorConnectionState.DiscoveringServices)
                                syncConnectedStateViews()
                                discoverServicesGuarded(gatt)
                            } else {
                                disconnectInternal(slot, markUserInitiated = false)
                                updateSlotState(slot, SensorConnectionState.Failed("Connection failed (status $status)"))
                                syncConnectedStateViews()
                            }
                        }
                        BluetoothProfile.STATE_DISCONNECTED -> {
                            disconnectInternal(slot, markUserInitiated = false)
                            _state.update { it.copy(lastControlMessage = "${slot.displayName} disconnected") }
                        }
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                scope.launch {
                    val ctx = slotContexts[slot] ?: return@launch
                    if (ctx.gatt !== gatt) return@launch
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        updateSlotState(slot, SensorConnectionState.Failed("Service discovery failed (status $status)"))
                        syncConnectedStateViews()
                        return@launch
                    }
                    subscribeAndReadSlotServices(ctx)
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                val charUuid = descriptor.characteristic?.uuid
                scope.launch {
                    val ctx = slotContexts[slot] ?: return@launch
                    if (ctx.gatt !== gatt) return@launch
                    if (slot == SensorSlot.controllableTrainer && charUuid == FtmsUuids.CONTROL_POINT) {
                        if (status == BluetoothGatt.GATT_SUCCESS) {
                            updateSlotState(slot, SensorConnectionState.Ready)
                            syncConnectedStateViews()
                            ctx.queue.onDescriptorWriteComplete()
                            runTrainerHandshake(ctx)
                            return@launch
                        } else {
                            updateSlotState(slot, SensorConnectionState.Failed("FTMS indication failed (status $status)"))
                            syncConnectedStateViews()
                        }
                    } else if (status == BluetoothGatt.GATT_SUCCESS &&
                        slotStatesMap[slot] != SensorConnectionState.Ready
                    ) {
                        updateSlotState(slot, SensorConnectionState.Ready)
                        syncConnectedStateViews()
                    }
                    ctx.queue.onDescriptorWriteComplete()
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                val isControlPoint = characteristic.uuid == FtmsUuids.CONTROL_POINT
                scope.launch {
                    val ctx = slotContexts[slot] ?: return@launch
                    if (ctx.gatt !== gatt) return@launch
                    ctx.queue.onCharacteristicWriteComplete(status, awaitIndication = isControlPoint)
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                val copy = value.clone()
                val uuid = characteristic.uuid
                scope.launch {
                    val ctx = slotContexts[slot] ?: return@launch
                    if (ctx.gatt !== gatt) return@launch
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        handleCharacteristicRead(ctx, uuid, copy)
                    }
                    ctx.queue.onCharacteristicReadComplete()
                }
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
                val copy = characteristic.value?.clone() ?: ByteArray(0)
                val uuid = characteristic.uuid
                scope.launch {
                    val ctx = slotContexts[slot] ?: return@launch
                    if (ctx.gatt !== gatt) return@launch
                    if (status == BluetoothGatt.GATT_SUCCESS && copy.isNotEmpty()) {
                        handleCharacteristicRead(ctx, uuid, copy)
                    }
                    ctx.queue.onCharacteristicReadComplete()
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                val copy = value.clone()
                val uuid = characteristic.uuid
                scope.launch {
                    val ctx = slotContexts[slot] ?: return@launch
                    if (ctx.gatt !== gatt) return@launch
                    handleCharacteristicNotification(ctx, uuid, copy)
                }
            }

            @Deprecated("Deprecated in API 33")
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
                val copy = characteristic.value?.clone() ?: return
                val uuid = characteristic.uuid
                scope.launch {
                    val ctx = slotContexts[slot] ?: return@launch
                    if (ctx.gatt !== gatt) return@launch
                    handleCharacteristicNotification(ctx, uuid, copy)
                }
            }
        }

    // MARK: - Characteristic Subscription & Reads

    private fun subscribeAndReadSlotServices(ctx: SlotContext) {
        val gatt = ctx.gatt
        var foundAny = false

        // Device Information Service (0x180A)
        gatt.getService(FtmsUuids.DEVICE_INFO_SERVICE)?.let { dis ->
            enqueueRead(ctx, dis.getCharacteristic(FtmsUuids.MANUFACTURER_NAME))
            enqueueRead(ctx, dis.getCharacteristic(FtmsUuids.MODEL_NUMBER))
            enqueueRead(ctx, dis.getCharacteristic(FtmsUuids.SERIAL_NUMBER))
            enqueueRead(ctx, dis.getCharacteristic(FtmsUuids.HARDWARE_REVISION))
            enqueueRead(ctx, dis.getCharacteristic(FtmsUuids.FIRMWARE_REVISION))
        }

        // Battery Service (0x180F)
        gatt.getService(FtmsUuids.BATTERY_SERVICE)?.let { bas ->
            val level = bas.getCharacteristic(FtmsUuids.BATTERY_LEVEL)
            enqueueRead(ctx, level)
            enqueueSubscription(ctx, level, indicate = false)
        }

        // FTMS (0x1826)
        gatt.getService(FtmsUuids.FTMS_SERVICE)?.let { ftms ->
            foundAny = true
            enqueueRead(ctx, ftms.getCharacteristic(FtmsUuids.FITNESS_MACHINE_FEATURE))
            enqueueRead(ctx, ftms.getCharacteristic(FtmsUuids.SUPPORTED_INCLINATION_RANGE))
            enqueueRead(ctx, ftms.getCharacteristic(FtmsUuids.SUPPORTED_RESISTANCE_RANGE))
            enqueueRead(ctx, ftms.getCharacteristic(FtmsUuids.SUPPORTED_POWER_RANGE))
            enqueueSubscription(ctx, ftms.getCharacteristic(FtmsUuids.INDOOR_BIKE_DATA), indicate = false)
            enqueueSubscription(ctx, ftms.getCharacteristic(FtmsUuids.MACHINE_STATUS), indicate = false)
            val cp = ftms.getCharacteristic(FtmsUuids.CONTROL_POINT)
            if (cp != null && ctx.slot == SensorSlot.controllableTrainer) {
                ctx.ftmsControlPoint = cp
                enqueueSubscription(ctx, cp, indicate = true)
            }
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.ftms)
        }

        // ANT+ FE-C over BLE
        gatt.getService(AntFecUuids.SERVICE)?.let { fec ->
            foundAny = true
            enqueueSubscription(ctx, fec.getCharacteristic(AntFecUuids.FE2C_RX), indicate = false)
            val tx = fec.getCharacteristic(AntFecUuids.FE2C_TX)
            if (tx != null && ctx.slot == SensorSlot.controllableTrainer) {
                ctx.antFecTx = tx
                if (ctx.ftmsControlPoint == null) {
                    updateDeviceProtocol(ctx.slot, DeviceProtocolKind.antFEC)
                }
                // Request Page 80 (Manufacturer) & Page 81 (Product) for Tacx NEO identification
                enqueueWrite(ctx, tx, AntFecProtocol.encodeRequestDataPage(0x50), isControlPoint = false)
                enqueueWrite(ctx, tx, AntFecProtocol.encodeRequestDataPage(0x51), isControlPoint = false)
            }
        }

        // Wahoo Legacy Trainer Control
        gatt.getService(FtmsUuids.CPS_SERVICE)?.getCharacteristic(WahooLegacyUuids.TRAINER_CONTROL)?.let { wahoo ->
            if (ctx.slot == SensorSlot.controllableTrainer) {
                ctx.wahooLegacyControl = wahoo
                enqueueSubscription(ctx, wahoo, indicate = true)
                if (ctx.ftmsControlPoint == null && ctx.antFecTx == null) {
                    enqueueWrite(ctx, wahoo, WahooLegacyProtocol.unlock(), isControlPoint = false)
                    updateDeviceProtocol(ctx.slot, DeviceProtocolKind.wahooLegacy)
                }
            }
        }

        // CPS (0x1818)
        gatt.getService(FtmsUuids.CPS_SERVICE)?.let { cps ->
            foundAny = true
            enqueueSubscription(ctx, cps.getCharacteristic(FtmsUuids.CYCLING_POWER_MEASUREMENT), indicate = false)
            val cp = cps.getCharacteristic(FtmsUuids.CPS_CONTROL_POINT)
            if (cp != null) {
                ctx.cpsControlPoint = cp
                enqueueSubscription(ctx, cp, indicate = true)
                updateDeviceCapabilities(ctx.slot) { it.copy(supportsCalibration = true) }
            }
        }

        // CSC (0x1816)
        gatt.getService(CscUuids.SERVICE)?.let { csc ->
            foundAny = true
            enqueueSubscription(ctx, csc.getCharacteristic(CscUuids.MEASUREMENT), indicate = false)
        }

        // HRM (0x180D)
        gatt.getService(HrmUuids.HEART_RATE_SERVICE)?.let { hrm ->
            foundAny = true
            enqueueSubscription(ctx, hrm.getCharacteristic(HrmUuids.HEART_RATE_MEASUREMENT), indicate = false)
            enqueueRead(ctx, hrm.getCharacteristic(HrmUuids.BODY_SENSOR_LOCATION))
        }

        // Concept2 PM5
        gatt.getService(Concept2Pm5Uuids.SERVICE)?.let { pm5 ->
            foundAny = true
            enqueueSubscription(ctx, pm5.getCharacteristic(Concept2Pm5Uuids.GENERAL_STATUS), indicate = false)
            enqueueSubscription(ctx, pm5.getCharacteristic(Concept2Pm5Uuids.ADDITIONAL_STATUS), indicate = false)
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.concept2PM5)
        }

        // Wahoo Headwind
        gatt.getService(WahooLegacyUuids.HEADWIND_SERVICE)?.let { hw ->
            foundAny = true
            val ch = hw.getCharacteristic(WahooLegacyUuids.HEADWIND_CHARACTERISTIC)
            ctx.headwindControl = ch
            enqueueSubscription(ctx, ch, indicate = false)
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.headwind)
        }

        // Elite Sterzo Smart
        gatt.getService(SterzoUuids.SERVICE)?.let { st ->
            foundAny = true
            ctx.sterzoControl = st.getCharacteristic(SterzoUuids.CONTROL_POINT)
            enqueueSubscription(ctx, st.getCharacteristic(SterzoUuids.STEERING_ANGLE), indicate = false)
            enqueueSubscription(ctx, st.getCharacteristic(SterzoUuids.CHALLENGE), indicate = true)
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.sterzoSteering)
        }

        // Zwift Controller (Play / Click / Ride)
        gatt.getService(ZwiftControllerUuids.SERVICE)?.let { zw ->
            foundAny = true
            val tx = zw.getCharacteristic(ZwiftControllerUuids.SYNC_TX)
            ctx.zwiftTx = tx
            enqueueSubscription(ctx, zw.getCharacteristic(ZwiftControllerUuids.ASYNC_CHAR), indicate = false)
            enqueueSubscription(ctx, zw.getCharacteristic(ZwiftControllerUuids.SYNC_RX), indicate = false)
            tx?.let { enqueueWrite(ctx, it, ZwiftControllerProtocol.handshake(), isControlPoint = false) }
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.zwiftController)
        }

        // CORE Body Temperature (Health Thermometer 0x1809)
        gatt.getService(CoreTempUuids.HEALTH_THERMOMETER_SERVICE)?.let { th ->
            foundAny = true
            enqueueSubscription(ctx, th.getCharacteristic(CoreTempUuids.TEMPERATURE_MEASUREMENT), indicate = true)
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.coreTemp)
        }

        // Echelon Connect BLE
        gatt.getService(EchelonUuids.SERVICE)?.let { ech ->
            foundAny = true
            val wr = ech.getCharacteristic(EchelonUuids.WRITE_CHAR)
            ctx.echelonWrite = wr
            enqueueSubscription(ctx, ech.getCharacteristic(EchelonUuids.NOTIFY_CHAR), indicate = false)
            wr?.let { char ->
                for (pkt in EchelonProtocol.handshakePackets()) {
                    enqueueWrite(ctx, char, pkt, isControlPoint = false)
                }
            }
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.echelonBLE)
        }

        // Electronic Shifting (Shimano Di2 / SRAM AXS)
        gatt.getService(ElectronicShiftingUuids.SHIMANO_DI2_SERVICE)?.let { di2 ->
            foundAny = true
            enqueueSubscription(ctx, di2.getCharacteristic(ElectronicShiftingUuids.SHIMANO_GEAR_CHAR), indicate = false)
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.electronicShifting)
        }
        gatt.getService(ElectronicShiftingUuids.SRAM_AXS_SERVICE)?.let { axs ->
            foundAny = true
            enqueueSubscription(ctx, axs.getCharacteristic(ElectronicShiftingUuids.SRAM_AXS_DATA_CHAR), indicate = false)
        }

        // Cycling Rearview Radar
        gatt.getService(CyclingRadarUuids.SERVICE)?.let { rad ->
            foundAny = true
            enqueueSubscription(ctx, rad.getCharacteristic(CyclingRadarUuids.MEASUREMENT), indicate = false)
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.cyclingRadar)
        }

        // Muscle Oxygen (Moxy SmO2)
        gatt.getService(MuscleOxygenUuids.MOXY_SERVICE)?.let { moxy ->
            foundAny = true
            enqueueSubscription(ctx, moxy.getCharacteristic(MuscleOxygenUuids.MOXY_DATA_CHAR), indicate = false)
            updateDeviceProtocol(ctx.slot, DeviceProtocolKind.muscleOxygen)
        }

        if (!foundAny) {
            updateSlotState(ctx.slot, SensorConnectionState.Failed("No supported cycling services found"))
            syncConnectedStateViews()
        } else if (ctx.ftmsControlPoint == null && slotStatesMap[ctx.slot] != SensorConnectionState.Ready) {
            updateSlotState(ctx.slot, SensorConnectionState.Ready)
            syncConnectedStateViews()
        }
    }

    private fun runTrainerHandshake(ctx: SlotContext) {
        if (ctx.handshakeStarted) return
        ctx.handshakeStarted = true
        _state.update { it.copy(lastControlMessage = "Requesting FTMS control…") }
        ctx.ftmsControlPoint?.let { cp ->
            enqueueWrite(ctx, cp, FtmsProtocol.requestControl(), isControlPoint = true)
            enqueueWrite(ctx, cp, FtmsProtocol.startOrResume(), isControlPoint = true)
        }
    }

    // MARK: - Incoming Reads & Notifications

    private fun handleCharacteristicRead(ctx: SlotContext, uuid: UUID, bytes: ByteArray) {
        when (uuid) {
            FtmsUuids.MANUFACTURER_NAME -> {
                val value = BleStandardHelpers.parseUtf8String(bytes) ?: return
                ctx.disManufacturer = value
                updateDeviceInfo(ctx.slot) { it.copy(brand = value, fitManufacturerID = DeviceCatalog.fitManufacturerId(value)) }
                refineProfileFromDis(ctx)
            }
            FtmsUuids.MODEL_NUMBER -> {
                val value = BleStandardHelpers.parseUtf8String(bytes) ?: return
                ctx.disModel = value
                updateDeviceInfo(ctx.slot) { it.copy(model = value) }
                refineProfileFromDis(ctx)
            }
            FtmsUuids.SERIAL_NUMBER -> {
                BleStandardHelpers.parseUtf8String(bytes)?.let { sn ->
                    updateDeviceInfo(ctx.slot) { it.copy(serialNumber = sn) }
                }
            }
            FtmsUuids.HARDWARE_REVISION -> {
                BleStandardHelpers.parseUtf8String(bytes)?.let { hw ->
                    updateDeviceInfo(ctx.slot) { it.copy(hardwareVersion = hw) }
                }
            }
            FtmsUuids.FIRMWARE_REVISION -> {
                BleStandardHelpers.parseUtf8String(bytes)?.let { fw ->
                    updateDeviceInfo(ctx.slot) { it.copy(firmwareVersion = fw) }
                }
            }
            FtmsUuids.BATTERY_LEVEL -> {
                BleStandardHelpers.parseBatteryLevel(bytes)?.let { pct ->
                    updateDeviceInfo(ctx.slot) { it.copy(batteryPercent = pct) }
                }
            }
            FtmsUuids.FITNESS_MACHINE_FEATURE -> {
                FtmsProtocol.parseFitnessMachineFeature(bytes)?.let { feat ->
                    updateDeviceCapabilities(ctx.slot) { caps ->
                        caps.copy(
                            supportsCadence = caps.supportsCadence || feat.supportsCadence,
                            supportsPower = caps.supportsPower || feat.supportsPowerMeasurement,
                            supportsHeartRate = caps.supportsHeartRate || feat.supportsHeartRateMeasurement,
                            supportsResistanceLevel = caps.supportsResistanceLevel || feat.supportsResistanceTarget,
                            supportsERG = caps.supportsERG || feat.supportsPowerTarget,
                            supportsSIM = caps.supportsSIM || feat.supportsIndoorBikeSimulation,
                            supportsCalibration = caps.supportsCalibration || feat.supportsSpinDown
                        )
                    }
                }
            }
            FtmsUuids.SUPPORTED_INCLINATION_RANGE -> {
                FtmsProtocol.parseSupportedInclinationRange(bytes)?.let { range ->
                    updateDeviceCapabilities(ctx.slot) {
                        it.copy(
                            minGradePercent = range.minPercent,
                            maxGradePercent = range.maxPercent
                        )
                    }
                }
            }
            FtmsUuids.SUPPORTED_POWER_RANGE -> {
                FtmsProtocol.parseSupportedPowerRange(bytes)?.let { range ->
                    updateDeviceCapabilities(ctx.slot) { it.copy(maxPowerWatts = range.maxWatts) }
                }
            }
        }
        syncConnectedStateViews()
    }

    private fun refineProfileFromDis(ctx: SlotContext) {
        val current = connectedDevicesMap[ctx.slot] ?: return
        val matched = DeviceCatalog.match(
            name = current.name,
            disManufacturer = ctx.disManufacturer,
            disModel = ctx.disModel
        ) ?: return
        updateDeviceInfo(ctx.slot) {
            it.copy(
                category = matched.category,
                brand = it.brand ?: matched.brand,
                model = it.model ?: matched.modelName,
                capabilities = matched.capabilities,
                fitManufacturerID = matched.fitManufacturerID
            )
        }
    }

    private fun handleCharacteristicNotification(ctx: SlotContext, uuid: UUID, bytes: ByteArray) {
        when (uuid) {
            FtmsUuids.BATTERY_LEVEL -> {
                BleStandardHelpers.parseBatteryLevel(bytes)?.let { pct ->
                    updateDeviceInfo(ctx.slot) { it.copy(batteryPercent = pct) }
                    syncConnectedStateViews()
                }
            }

            FtmsUuids.INDOOR_BIKE_DATA -> {
                val parsed = FtmsProtocol.parseIndoorBikeData(bytes) ?: return
                ctx.hasReceivedIndoorBikeData = true
                if (ctx.slot == SensorSlot.controllableTrainer) {
                    parsed.instantaneousPowerWatts?.let { rawTrainerPower = it }
                    parsed.instantaneousCadenceRPM?.let { rawTrainerCadence = it }
                    parsed.instantaneousSpeedKMH?.let { rawTrainerSpeed = it }
                    parsed.heartRateBPM?.let { rawTrainerHR = it }
                    rawTrainerProtocol = DeviceProtocolKind.ftms
                    recomputeArbitratedTelemetry()
                }
            }

            FtmsUuids.CONTROL_POINT -> {
                val resp = FtmsProtocol.parseControlResponse(bytes)
                if (resp != null) {
                    when {
                        resp.requestOpCode == 0x00 && resp.isSuccess -> {
                            _state.update {
                                it.copy(
                                    hasFtmsControl = true,
                                    lastControlMessage = "FTMS control active"
                                )
                            }
                        }
                        resp.requestOpCode == 0x07 && resp.isSuccess -> {
                            _state.update { it.copy(lastControlMessage = "Session running") }
                        }
                        resp.requestOpCode == 0x11 && !resp.isSuccess -> {
                            _state.update { it.copy(lastControlMessage = "SIM error: ${resp.resultDescription}") }
                        }
                        resp.requestOpCode == 0x05 && !resp.isSuccess -> {
                            _state.update { it.copy(lastControlMessage = "ERG error: ${resp.resultDescription}") }
                        }
                        resp.requestOpCode == 0x13 -> {
                            _state.update {
                                it.copy(
                                    lastControlMessage = if (resp.isSuccess) {
                                        "Spin-down calibration complete"
                                    } else {
                                        "Spin-down error: ${resp.resultDescription}"
                                    }
                                )
                            }
                        }
                    }
                }
                ctx.queue.onControlIndicationReceived()
            }

            FtmsUuids.CPS_CONTROL_POINT -> {
                val resp = FtmsProtocol.parseCpsControlResponse(bytes)
                if (resp != null) {
                    _state.update {
                        it.copy(
                            lastControlMessage = if (resp.isSuccess) {
                                "Power meter zero-offset calibrated"
                            } else {
                                "Calibration error: ${resp.resultDescription}"
                            }
                        )
                    }
                }
            }

            FtmsUuids.CYCLING_POWER_MEASUREMENT -> {
                val cps = FtmsProtocol.parseCyclingPowerMeasurement(bytes) ?: return
                val leftBalance = cps.pedalPowerBalancePercent?.let { bal ->
                    if (cps.pedalPowerBalanceIsRightReference == true) 100.0 - bal else bal
                }
                val cad = if (cps.cumulativeCrankRevolutions != null && cps.lastCrankEventTime != null) {
                    computeCadenceFromCrank(ctx, cps.cumulativeCrankRevolutions, cps.lastCrankEventTime)
                } else {
                    null
                }
                if (ctx.slot == SensorSlot.powerMeter) {
                    rawPmPower = cps.instantaneousPowerWatts
                    leftBalance?.let { rawPmBalance = it }
                    cad?.let { rawPmCadence = it }
                    recomputeArbitratedTelemetry()
                } else if (ctx.slot == SensorSlot.controllableTrainer && !ctx.hasReceivedIndoorBikeData) {
                    rawTrainerPower = cps.instantaneousPowerWatts
                    leftBalance?.let { rawTrainerBalance = it }
                    cad?.let { rawTrainerCadence = it }
                    recomputeArbitratedTelemetry()
                }
            }

            CscUuids.MEASUREMENT -> {
                val csc = CscProtocol.parseMeasurement(bytes) ?: return
                val kin = cscTracker.update(csc)
                kin.speedKMH?.let { rawCscSpeed = it }
                kin.cadenceRPM?.let { rawCscCadence = it }
                recomputeArbitratedTelemetry()
            }

            HrmUuids.HEART_RATE_MEASUREMENT -> {
                val detailed = HrmProtocol.parseDetailedMeasurement(bytes) ?: return
                rawHrmBpm = detailed.bpm
                if (detailed.sensorContactSupported) {
                    rawHrmContact = detailed.sensorContactDetected
                }
                HrmProtocol.computeRmssd(detailed.rrIntervalsMS)?.let { rawHrmRmssd = it }
                recomputeArbitratedTelemetry()
            }

            AntFecUuids.FE2C_RX -> {
                when (val frame = AntFecProtocol.parseFrame(bytes)) {
                    is AntFecFrame.GeneralData -> {
                        frame.data.speedKMH?.let { if (!ctx.hasReceivedIndoorBikeData) rawTrainerSpeed = it }
                        frame.data.heartRateBPM?.let { rawTrainerHR = it }
                        recomputeArbitratedTelemetry()
                    }
                    is AntFecFrame.StationaryBikeData -> {
                        frame.data.instantaneousPowerWatts?.let {
                            if (!ctx.hasReceivedIndoorBikeData) rawTrainerPower = it
                        }
                        frame.data.instantaneousCadenceRPM?.let {
                            if (!ctx.hasReceivedIndoorBikeData) rawTrainerCadence = it
                        }
                        if (rawTrainerProtocol == null) rawTrainerProtocol = DeviceProtocolKind.antFEC
                        recomputeArbitratedTelemetry()
                    }
                    is AntFecFrame.ManufacturerInfo -> {
                        val info = frame.data
                        updateDeviceInfo(ctx.slot) { it.copy(fitManufacturerID = info.manufacturerID) }
                        if (info.manufacturerID == 89 && (info.modelNumber == 2875 || info.modelNumber == 2800 || info.modelNumber == 2850)) {
                            val profileId = if (info.modelNumber == 2875) "tacx_neo_2t" else "tacx_neo_smart"
                            DeviceCatalog.profile(profileId)?.let { neo ->
                                updateDeviceInfo(ctx.slot) {
                                    it.copy(
                                        brand = neo.brand,
                                        model = neo.modelName,
                                        capabilities = neo.capabilities,
                                        fitManufacturerID = neo.fitManufacturerID
                                    )
                                }
                            }
                        }
                        syncConnectedStateViews()
                    }
                    is AntFecFrame.ProductInfo -> {
                        updateDeviceInfo(ctx.slot) {
                            it.copy(
                                firmwareVersion = frame.data.swRevision,
                                serialNumber = frame.data.serialNumber?.toString() ?: it.serialNumber
                            )
                        }
                        syncConnectedStateViews()
                    }
                    is AntFecFrame.CommandStatus -> {
                        if (frame.data.isSuccess) {
                            _state.update { it.copy(hasFtmsControl = true) }
                        }
                    }
                    else -> Unit
                }
            }

            Concept2Pm5Uuids.ADDITIONAL_STATUS -> {
                Concept2Pm5Protocol.parseAdditionalStatus(bytes)?.let { st ->
                    rawTrainerPower = st.powerWatts
                    rawTrainerCadence = st.cadenceRPM
                    st.heartRateBPM?.let { rawTrainerHR = it }
                    rawTrainerProtocol = DeviceProtocolKind.concept2PM5
                    recomputeArbitratedTelemetry()
                }
            }

            WahooLegacyUuids.HEADWIND_CHARACTERISTIC -> {
                WahooHeadwindProtocol.parseState(bytes)?.let { hw ->
                    activeHeadwindPercent = hw.speedPercent
                    _ecosystemState.update { it.copy(fanSpeedPercent = hw.speedPercent) }
                }
            }

            SterzoUuids.CHALLENGE -> {
                ctx.sterzoControl?.let { cp ->
                    enqueueWrite(ctx, cp, SterzoProtocol.activationChallengeResponse(), isControlPoint = false)
                }
            }

            SterzoUuids.STEERING_ANGLE -> {
                SterzoProtocol.parseSteeringAngle(bytes)?.let { angle ->
                    rawSteeringAngle = angle
                    recomputeArbitratedTelemetry()
                }
            }

            ZwiftControllerUuids.ASYNC_CHAR, ZwiftControllerUuids.SYNC_RX -> {
                when (ZwiftControllerProtocol.parseEvent(bytes)) {
                    ZwiftControllerEvent.ShiftUp -> {
                        rawVirtualGear = ((rawVirtualGear ?: 12) + 1).coerceIn(1, 24)
                        recomputeArbitratedTelemetry()
                    }
                    ZwiftControllerEvent.ShiftDown -> {
                        rawVirtualGear = ((rawVirtualGear ?: 12) - 1).coerceIn(1, 24)
                        recomputeArbitratedTelemetry()
                    }
                    ZwiftControllerEvent.SteerLeft -> {
                        rawSteeringAngle = -15.0
                        recomputeArbitratedTelemetry()
                    }
                    ZwiftControllerEvent.SteerRight -> {
                        rawSteeringAngle = 15.0
                        recomputeArbitratedTelemetry()
                    }
                    else -> Unit
                }
            }

            CoreTempUuids.TEMPERATURE_MEASUREMENT -> {
                CoreTempProtocol.parseTemperatureCelsius(bytes)?.let { temp ->
                    rawCoreTemp = temp
                    recomputeArbitratedTelemetry()
                }
            }

            EchelonUuids.NOTIFY_CHAR -> {
                EchelonProtocol.parseSensorPacket(bytes)?.let { ech ->
                    rawTrainerPower = ech.estimatedPowerWatts
                    rawTrainerCadence = ech.cadenceRPM
                    rawTrainerProtocol = DeviceProtocolKind.echelonBLE
                    recomputeArbitratedTelemetry()
                }
            }

            ElectronicShiftingUuids.SHIMANO_GEAR_CHAR -> {
                ElectronicShiftingProtocol.parseShimanoDi2(bytes)?.let { gear ->
                    rawDrivetrainGearLabel = gear.gearLabel
                    gear.batteryPercent?.let { pct -> updateDeviceInfo(ctx.slot) { it.copy(batteryPercent = pct) } }
                    recomputeArbitratedTelemetry()
                }
            }

            ElectronicShiftingUuids.SRAM_AXS_DATA_CHAR -> {
                val gear = ElectronicShiftingProtocol.parseSramAxs(bytes)
                if (gear != null) {
                    rawDrivetrainGearLabel = gear.gearLabel
                    gear.batteryPercent?.let { pct -> updateDeviceInfo(ctx.slot) { it.copy(batteryPercent = pct) } }
                    recomputeArbitratedTelemetry()
                } else {
                    TirePressureProtocol.parsePacket(bytes)?.let { tpms ->
                        rawTirePressurePSI = tpms.psi
                        recomputeArbitratedTelemetry()
                    }
                }
            }

            CyclingRadarUuids.MEASUREMENT -> {
                CyclingRadarProtocol.parsePacket(bytes)?.let { frame ->
                    rawRadarThreatCount = frame.targets.size
                    rawRadarNearestMeters = frame.nearestMeters
                    recomputeArbitratedTelemetry()
                }
            }

            MuscleOxygenUuids.MOXY_DATA_CHAR -> {
                MuscleOxygenProtocol.parseMoxyPacket(bytes)?.let { m ->
                    rawSmo2 = m.smo2Percent
                    recomputeArbitratedTelemetry()
                }
            }
        }
    }

    private fun computeCadenceFromCrank(ctx: SlotContext, revs: Int, eventTime: Int): Double? {
        val prevRevs = ctx.lastCrankRevs
        val prevTime = ctx.lastCrankEventTime
        ctx.lastCrankRevs = revs
        ctx.lastCrankEventTime = eventTime
        if (prevRevs == null || prevTime == null) return null

        val dRevs = (revs - prevRevs) and 0xFFFF
        val dTicks = (eventTime - prevTime) and 0xFFFF
        if (dTicks <= 0 || dRevs < 0) return null

        val dtSeconds = dTicks / 1024.0
        if (dtSeconds <= 0.1 || dtSeconds >= 5.0) return null

        val rpm = (dRevs / dtSeconds) * 60.0
        return if (rpm <= 220.0) rpm else null
    }

    // MARK: - Telemetry Arbitration & State Synchronization

    private fun recomputeArbitratedTelemetry() {
        val eco = _ecosystemState.value
        val input = TelemetrySourceInput(
            trainerPowerWatts = rawTrainerPower,
            trainerCadenceRPM = rawTrainerCadence,
            trainerSpeedKMH = rawTrainerSpeed,
            trainerHeartRateBPM = rawTrainerHR,
            trainerLeftRightBalance = rawTrainerBalance,
            trainerProtocol = rawTrainerProtocol,
            trainerName = connectedDevicesMap[SensorSlot.controllableTrainer]?.name,
            powerMeterWatts = rawPmPower,
            powerMeterCadenceRPM = rawPmCadence,
            powerMeterLeftRightBalance = rawPmBalance,
            powerMeterName = connectedDevicesMap[SensorSlot.powerMeter]?.name,
            cscSpeedKMH = rawCscSpeed,
            cscCadenceRPM = rawCscCadence,
            cscSensorName = connectedDevicesMap[SensorSlot.speedSensor]?.name
                ?: connectedDevicesMap[SensorSlot.cadenceSensor]?.name,
            hrmBPM = rawHrmBpm,
            hrmRmssdMs = rawHrmRmssd,
            hrmContactDetected = rawHrmContact,
            hrmName = connectedDevicesMap[SensorSlot.heartRateMonitor]?.name,
            coreTempCelsius = rawCoreTemp,
            steeringAngleDegrees = rawSteeringAngle,
            virtualGear = rawVirtualGear,
            smo2Percent = rawSmo2,
            radarThreatCount = rawRadarThreatCount,
            radarNearestMeters = rawRadarNearestMeters,
            drivetrainGearLabel = rawDrivetrainGearLabel,
            tirePressurePSI = rawTirePressurePSI,
            preferPowerMeterSource = eco.preferPowerMeterSource,
            classicTrainerCurveId = eco.classicTrainerCurveId
        )
        val out = TelemetryArbitrator.arbitrate(input)
        val hasPower = rawPmPower != null || rawTrainerPower != null || rawCscSpeed != null

        _ecosystemState.update {
            it.copy(
                leftRightBalancePercent = out.leftRightBalancePercent,
                hrvRmssdMs = out.hrvRmssdMs,
                coreTempCelsius = out.coreTempCelsius,
                steeringAngleDegrees = out.steeringAngleDegrees,
                virtualGear = out.virtualGear,
                fanSpeedPercent = activeHeadwindPercent,
                hrmContactDetected = out.hrmContactDetected,
                powerSourceLabel = out.powerSourceLabel,
                activeProtocolBadge = out.activeProtocolKind?.badgeLabel ?: "OFF",
                activeRoadSurfacePattern = activeRoadSurfacePattern,
                smo2Percent = out.smo2Percent,
                radarThreatCount = out.radarThreatCount,
                radarNearestMeters = out.radarNearestMeters,
                drivetrainGearLabel = out.drivetrainGearLabel,
                tirePressurePSI = out.tirePressurePSI,
                hasAnyPowerSource = hasPower
            )
        }

        _state.update {
            it.copy(
                powerWatts = out.powerWatts,
                cadenceRPM = out.cadenceRPM,
                speedKMH = out.speedKMH,
                heartRateBPM = out.heartRateBPM
            )
        }
    }

    private fun updateSlotState(slot: SensorSlot, next: SensorConnectionState) {
        slotStatesMap[slot] = next
    }

    private fun updateDeviceProtocol(slot: SensorSlot, protocol: DeviceProtocolKind) {
        updateDeviceInfo(slot) { it.copy(protocolUsed = protocol) }
    }

    private fun updateDeviceCapabilities(
        slot: SensorSlot,
        transform: (DeviceCapabilities) -> DeviceCapabilities
    ) {
        updateDeviceInfo(slot) { it.copy(capabilities = transform(it.capabilities)) }
    }

    private fun updateDeviceInfo(
        slot: SensorSlot,
        transform: (ConnectedDeviceInfo) -> ConnectedDeviceInfo
    ) {
        val existing = connectedDevicesMap[slot] ?: return
        connectedDevicesMap[slot] = transform(existing).copy(lastUpdatedEpochMillis = System.currentTimeMillis())
    }

    private fun syncConnectedStateViews() {
        val trainer = connectedDevicesMap[SensorSlot.controllableTrainer]
        val hrm = connectedDevicesMap[SensorSlot.heartRateMonitor]
        val trainerCaps = trainer?.capabilities
        val supportsRoadFeel = trainerCaps?.supportsRoadFeel == true || slotContexts[SensorSlot.controllableTrainer]?.antFecTx != null
        val supportsDownhill = trainerCaps?.supportsDownhillDrive == true
        val supportsTilt = trainerCaps?.supportsTilt == true
        val minGrade = trainerCaps?.minGradePercent ?: FtmsProtocol.MIN_GRADE_PERCENT
        val maxGrade = trainerCaps?.maxGradePercent ?: FtmsProtocol.MAX_GRADE_PERCENT

        _ecosystemState.update {
            it.copy(
                connectedDevices = connectedDevicesMap.toMap(),
                slotStates = slotStatesMap.toMap(),
                activeControlProtocol = trainer?.protocolUsed,
                supportsRoadFeel = supportsRoadFeel,
                supportsDownhillDrive = supportsDownhill,
                supportsPhysicalTilt = supportsTilt,
                activeMinGradePercent = minGrade,
                activeMaxGradePercent = maxGrade,
                activeProtocolBadge = trainer?.protocolUsed?.badgeLabel
                    ?: connectedDevicesMap[SensorSlot.powerMeter]?.protocolUsed?.badgeLabel
                    ?: "OFF"
            )
        }
        _state.update {
            it.copy(
                bikeState = slotStatesMap[SensorSlot.controllableTrainer] ?: SensorConnectionState.Disconnected,
                connectedBikeName = trainer?.name,
                hrmState = slotStatesMap[SensorSlot.heartRateMonitor] ?: SensorConnectionState.Disconnected,
                connectedHrmName = hrm?.name
            )
        }
    }

    // MARK: - Persistence Helpers

    private fun saveSlotAddress(slot: SensorSlot, address: String) {
        prefs.edit().putString("bayride.slot.${slot.name}", address).apply()
        if (slot == SensorSlot.controllableTrainer) {
            prefs.edit().putString(KEY_LAST_BIKE_ADDRESS, address).apply()
        } else if (slot == SensorSlot.heartRateMonitor) {
            prefs.edit().putString(KEY_LAST_HRM_ADDRESS, address).apply()
        }
    }

    private fun loadSlotAddress(slot: SensorSlot): String? {
        prefs.getString("bayride.slot.${slot.name}", null)?.let { return it }
        return when (slot) {
            SensorSlot.controllableTrainer -> prefs.getString(KEY_LAST_BIKE_ADDRESS, null)
            SensorSlot.heartRateMonitor -> prefs.getString(KEY_LAST_HRM_ADDRESS, null)
            else -> null
        }
    }

    // MARK: - Serialized GATT Operation Queue

    private sealed interface GattOperation {
        data class ReadCharacteristic(
            val gatt: BluetoothGatt,
            val characteristic: BluetoothGattCharacteristic
        ) : GattOperation

        data class WriteDescriptor(
            val gatt: BluetoothGatt,
            val descriptor: BluetoothGattDescriptor,
            val value: ByteArray
        ) : GattOperation

        data class WriteCharacteristic(
            val gatt: BluetoothGatt,
            val characteristic: BluetoothGattCharacteristic,
            val value: ByteArray,
            val isControlPoint: Boolean,
            val coalesceOpCode: Int? = null
        ) : GattOperation
    }

    private fun enqueueRead(ctx: SlotContext, characteristic: BluetoothGattCharacteristic?) {
        characteristic ?: return
        ctx.queue.enqueue(GattOperation.ReadCharacteristic(ctx.gatt, characteristic))
    }

    private fun enqueueSubscription(
        ctx: SlotContext,
        characteristic: BluetoothGattCharacteristic?,
        indicate: Boolean
    ) {
        characteristic ?: return
        setCharacteristicNotificationGuarded(ctx.gatt, characteristic, true)
        val cccd = characteristic.getDescriptor(FtmsUuids.CCCD) ?: return
        val value = if (indicate) {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        }
        ctx.queue.enqueue(GattOperation.WriteDescriptor(ctx.gatt, cccd, value))
    }

    private fun enqueueWrite(
        ctx: SlotContext,
        characteristic: BluetoothGattCharacteristic,
        payload: ByteArray,
        isControlPoint: Boolean,
        coalesceOpCode: Int? = null
    ) {
        ctx.queue.enqueue(
            GattOperation.WriteCharacteristic(
                gatt = ctx.gatt,
                characteristic = characteristic,
                value = payload,
                isControlPoint = isControlPoint,
                coalesceOpCode = coalesceOpCode
            )
        )
    }

    private inner class DeviceGattQueue {
        private val queue = ArrayDeque<GattOperation>()
        private var inFlightOp: GattOperation? = null
        private var timeoutJob: Job? = null

        fun enqueue(op: GattOperation) {
            if (op is GattOperation.WriteCharacteristic && op.coalesceOpCode != null) {
                val targetOp = op.coalesceOpCode
                queue.removeAll { queued ->
                    queued is GattOperation.WriteCharacteristic && queued.coalesceOpCode == targetOp
                }
            }
            queue.addLast(op)
            processNext()
        }

        fun onCharacteristicReadComplete() {
            if (inFlightOp is GattOperation.ReadCharacteristic) {
                completeInFlight()
            }
        }

        fun onDescriptorWriteComplete() {
            if (inFlightOp is GattOperation.WriteDescriptor) {
                completeInFlight()
            }
        }

        fun onCharacteristicWriteComplete(status: Int, awaitIndication: Boolean) {
            val op = inFlightOp as? GattOperation.WriteCharacteristic ?: return
            if (status != BluetoothGatt.GATT_SUCCESS || !awaitIndication) {
                completeInFlight()
            } else if (op.isControlPoint && timeoutJob?.isActive != true) {
                armTimeout()
            }
        }

        fun onControlIndicationReceived() {
            val op = inFlightOp as? GattOperation.WriteCharacteristic ?: return
            if (op.isControlPoint) {
                completeInFlight()
            }
        }

        fun clear() {
            timeoutJob?.cancel()
            timeoutJob = null
            inFlightOp = null
            queue.clear()
        }

        private fun completeInFlight() {
            timeoutJob?.cancel()
            timeoutJob = null
            inFlightOp = null
            processNext()
        }

        private fun armTimeout() {
            timeoutJob?.cancel()
            timeoutJob = scope.launch {
                delay(GATT_OPERATION_TIMEOUT_MS)
                if (inFlightOp != null) {
                    completeInFlight()
                }
            }
        }

        private fun processNext() {
            if (inFlightOp != null) return
            val next = queue.removeFirstOrNull() ?: return
            inFlightOp = next

            val started = when (next) {
                is GattOperation.ReadCharacteristic ->
                    readCharacteristicGuarded(next.gatt, next.characteristic)
                is GattOperation.WriteDescriptor ->
                    writeDescriptorCompat(next.gatt, next.descriptor, next.value)
                is GattOperation.WriteCharacteristic ->
                    writeCharacteristicCompat(next.gatt, next.characteristic, next.value)
            }

            if (started) {
                armTimeout()
            } else {
                inFlightOp = null
                processNext()
            }
        }
    }

    // MARK: - Permission-Guarded Bluetooth Helpers

    private fun getRemoteDeviceSafe(address: String): BluetoothDevice? =
        try {
            bluetoothAdapter?.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice): String? {
        if (!hasConnectPermission()) return null
        return try {
            device.name
        } catch (_: SecurityException) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectGattGuarded(
        device: BluetoothDevice,
        callback: BluetoothGattCallback
    ): BluetoothGatt? {
        if (!hasConnectPermission()) return null
        return try {
            device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (_: SecurityException) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun discoverServicesGuarded(gatt: BluetoothGatt) {
        if (!hasConnectPermission()) return
        try {
            gatt.discoverServices()
        } catch (_: SecurityException) {
            _state.update { it.copy(availability = BluetoothAvailability.Unauthorized) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGattGuarded(gatt: BluetoothGatt) {
        if (!hasConnectPermission()) return
        try {
            gatt.disconnect()
        } catch (_: SecurityException) {
            // Best effort
        }
        try {
            gatt.close()
        } catch (_: SecurityException) {
            // Best effort
        }
    }

    @SuppressLint("MissingPermission")
    private fun setCharacteristicNotificationGuarded(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        enable: Boolean
    ) {
        if (!hasConnectPermission()) return
        try {
            gatt.setCharacteristicNotification(characteristic, enable)
        } catch (_: SecurityException) {
            // Handled via permission state
        }
    }

    @SuppressLint("MissingPermission")
    private fun readCharacteristicGuarded(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ): Boolean {
        if (!hasConnectPermission()) return false
        return try {
            gatt.readCharacteristic(characteristic)
        } catch (_: SecurityException) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ): Boolean {
        if (!hasConnectPermission()) return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = value
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
        } catch (_: SecurityException) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeCharacteristicCompat(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        payload: ByteArray
    ): Boolean {
        if (!hasConnectPermission()) return false
        val writeType = if ((characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(characteristic, payload, writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                characteristic.value = payload
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(characteristic)
            }
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        private const val PREFS_NAME = "bayride_bluetooth"
        private const val KEY_LAST_BIKE_ADDRESS = "bayride.lastBikeAddress"
        private const val KEY_LAST_HRM_ADDRESS = "bayride.lastHrmAddress"
        private const val KEY_WHEEL_CIRC_MM = "bayride.wheelCircumferenceMM"
        private const val KEY_CLASSIC_CURVE = "bayride.classicTrainerCurveId"
        private const val KEY_PREFER_PM = "bayride.preferPowerMeterSource"
        private const val GATT_OPERATION_TIMEOUT_MS = 1_500L

        fun requiredPermissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }

        fun requiredAdvertisePermissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE)
            } else {
                emptyArray()
            }
    }
}
