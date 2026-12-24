package com.bayride.app.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager as AndroidBluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.bayride.app.bluetooth.protocols.CscUuids
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Exposes standard BLE GATT peripheral services (Cycling Power 0x1818,
 * Cycling Speed & Cadence 0x1816, and optional Heart Rate 0x180D) so bike
 * computers such as Garmin Edge, Wahoo ELEMNT, Hammerhead Karoo, Coros Dura,
 * and Bryton Rider can pair directly with BayRide as a sensor source.
 *
 * Waits for `onServiceAdded` for every queued service before calling `startAdvertising()`,
 * guards `BLUETOOTH_ADVERTISE` / `BLUETOOTH_CONNECT` on API 31+, and degrades gracefully
 * when `bluetoothLeAdvertiser` is null (e.g., emulators or unsupported chipsets).
 */
class BikeComputerBridge(context: Context) {

    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val androidBtManager: AndroidBluetoothManager? =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? AndroidBluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = androidBtManager?.adapter
    private val bleAdvertiser: BluetoothLeAdvertiser?
        get() = try {
            bluetoothAdapter?.bluetoothLeAdvertiser
        } catch (_: SecurityException) {
            null
        }

    private val _state = MutableStateFlow(BikeComputerBridgeUiState())
    val state: StateFlow<BikeComputerBridgeUiState> = _state.asStateFlow()

    private var gattServer: BluetoothGattServer? = null
    private var cpsMeasurementChar: BluetoothGattCharacteristic? = null
    private var cscMeasurementChar: BluetoothGattCharacteristic? = null
    private var hrMeasurementChar: BluetoothGattCharacteristic? = null

    private var wantsBroadcast: Boolean = false
    private var isAdvertisingActive: Boolean = false
    private val pendingServicesQueue = ArrayDeque<BluetoothGattService>()
    private val subscribedDevicesByChar = mutableMapOf<UUID, MutableSet<String>>()
    private val connectedDevicesByAddress = mutableMapOf<String, BluetoothDevice>()

    // Cumulative kinematic state for CSC and CPS revolution fields
    private var lastUpdateMillis: Long? = null
    private var wheelRevAccumulator: Double = 0.0
    private var wheelTimeSinceEvent: Double = 0.0
    private var wheelRevsTotal: Long = 0L
    private var wheelEventTime1024: Int = 0
    private var crankRevAccumulator: Double = 0.0
    private var crankTimeSinceEvent: Double = 0.0
    private var crankRevsTotal: Int = 0
    private var crankEventTime1024: Int = 0

    fun setBroadcastName(name: String) {
        val clean = name.trim().ifEmpty { "BayRide Sensor Bridge" }
        _state.update { it.copy(broadcastName = clean) }
    }

    fun setBroadcastHeartRate(enabled: Boolean) {
        val changed = _state.value.broadcastHeartRate != enabled
        _state.update { it.copy(broadcastHeartRate = enabled) }
        if (changed && wantsBroadcast) {
            startBroadcasting()
        }
    }

    fun hasAdvertisePermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            isPermissionGranted(Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            true
        }

    fun hasConnectPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            isPermissionGranted(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true
        }

    private fun isPermissionGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    // MARK: - Lifecycle

    @SuppressLint("MissingPermission")
    fun startBroadcasting() {
        wantsBroadcast = true
        _state.update { it.copy(isEnabled = true) }

        val adapter = bluetoothAdapter
        if (adapter == null) {
            setErrorState(BikeComputerBridgeState.Unsupported, "BLE peripheral mode unsupported on this device")
            return
        }
        if (!hasAdvertisePermission() || !hasConnectPermission()) {
            setErrorState(BikeComputerBridgeState.Unauthorized, "Bluetooth advertise/connect permission required")
            return
        }
        val enabled = try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            false
        }
        if (!enabled) {
            setErrorState(BikeComputerBridgeState.PoweredOff, "Turn on Bluetooth to broadcast sensors")
            return
        }
        if (!adapter.isMultipleAdvertisementSupported || bleAdvertiser == null) {
            setErrorState(BikeComputerBridgeState.Unsupported, "BLE advertising unsupported on this device")
            return
        }

        stopGattServerAndAdvertising(keepEnabledFlag = true)

        val server = try {
            androidBtManager?.openGattServer(appContext, gattServerCallback)
        } catch (_: SecurityException) {
            null
        }
        if (server == null) {
            setErrorState(BikeComputerBridgeState.Error("Failed to open GATT server"), "Failed to open GATT server")
            return
        }
        gattServer = server

        configureAndQueueServices(includeHeartRate = _state.value.broadcastHeartRate)
        _state.update { it.copy(statusMessage = "Configuring BLE bridge services…") }
        addNextPendingService()
    }

    fun stopBroadcasting() {
        wantsBroadcast = false
        lastUpdateMillis = null
        wheelTimeSinceEvent = 0.0
        crankTimeSinceEvent = 0.0
        stopGattServerAndAdvertising(keepEnabledFlag = false)
        _state.update {
            it.copy(
                isEnabled = false,
                bridgeState = BikeComputerBridgeState.Idle,
                subscriberCount = 0,
                statusMessage = "Bridge off"
            )
        }
    }

    fun cleanup() {
        stopBroadcasting()
        scope.cancel()
    }

    @SuppressLint("MissingPermission")
    private fun stopGattServerAndAdvertising(keepEnabledFlag: Boolean) {
        pendingServicesQueue.clear()
        subscribedDevicesByChar.clear()
        connectedDevicesByAddress.clear()

        if (isAdvertisingActive && hasAdvertisePermission()) {
            try {
                bleAdvertiser?.stopAdvertising(advertiseCallback)
            } catch (_: SecurityException) {
                // Ignored during teardown
            } catch (_: IllegalStateException) {
                // Adapter already off
            }
        }
        isAdvertisingActive = false

        val server = gattServer
        gattServer = null
        cpsMeasurementChar = null
        cscMeasurementChar = null
        hrMeasurementChar = null
        if (server != null && hasConnectPermission()) {
            try {
                server.clearServices()
            } catch (_: SecurityException) {
                // Best effort
            }
            try {
                server.close()
            } catch (_: SecurityException) {
                // Best effort
            }
        }
        if (!keepEnabledFlag) {
            _state.update { it.copy(subscriberCount = 0) }
        }
    }

    private fun setErrorState(bridgeState: BikeComputerBridgeState, message: String) {
        _state.update {
            it.copy(
                bridgeState = bridgeState,
                statusMessage = message
            )
        }
    }

    // MARK: - Service Setup (serialized via onServiceAdded)

    private fun configureAndQueueServices(includeHeartRate: Boolean) {
        pendingServicesQueue.clear()

        // 1. Cycling Power Service (0x1818)
        val cpsService = BluetoothGattService(FtmsUuids.CPS_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val cpsMeas = BluetoothGattCharacteristic(
            FtmsUuids.CYCLING_POWER_MEASUREMENT,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            0
        ).apply {
            addDescriptor(buildCccdDescriptor())
        }
        val cpsFeat = BluetoothGattCharacteristic(
            FtmsUuids.CPS_FEATURE,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        val cpsLoc = BluetoothGattCharacteristic(
            FtmsUuids.SENSOR_LOCATION,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        cpsService.addCharacteristic(cpsMeas)
        cpsService.addCharacteristic(cpsFeat)
        cpsService.addCharacteristic(cpsLoc)
        cpsMeasurementChar = cpsMeas
        pendingServicesQueue.addLast(cpsService)

        // 2. Cycling Speed & Cadence Service (0x1816)
        val cscService = BluetoothGattService(CscUuids.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val cscMeas = BluetoothGattCharacteristic(
            CscUuids.MEASUREMENT,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            0
        ).apply {
            addDescriptor(buildCccdDescriptor())
        }
        val cscFeat = BluetoothGattCharacteristic(
            CscUuids.FEATURE,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        cscService.addCharacteristic(cscMeas)
        cscService.addCharacteristic(cscFeat)
        cscMeasurementChar = cscMeas
        pendingServicesQueue.addLast(cscService)

        // 3. Optional Heart Rate Service (0x180D)
        if (includeHeartRate) {
            val hrService = BluetoothGattService(HrmUuids.HEART_RATE_SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            val hrMeas = BluetoothGattCharacteristic(
                HrmUuids.HEART_RATE_MEASUREMENT,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                0
            ).apply {
                addDescriptor(buildCccdDescriptor())
            }
            val hrLoc = BluetoothGattCharacteristic(
                HrmUuids.BODY_SENSOR_LOCATION,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
            hrService.addCharacteristic(hrMeas)
            hrService.addCharacteristic(hrLoc)
            hrMeasurementChar = hrMeas
            pendingServicesQueue.addLast(hrService)
        } else {
            hrMeasurementChar = null
        }
    }

    private fun buildCccdDescriptor(): BluetoothGattDescriptor =
        BluetoothGattDescriptor(
            FtmsUuids.CCCD,
            BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
        )

    @SuppressLint("MissingPermission")
    private fun addNextPendingService() {
        val server = gattServer ?: return
        val next = pendingServicesQueue.removeFirstOrNull()
        if (next == null) {
            beginAdvertising()
            return
        }
        if (!hasConnectPermission()) {
            setErrorState(BikeComputerBridgeState.Unauthorized, "Bluetooth connect permission required")
            return
        }
        val started = try {
            server.addService(next)
        } catch (_: SecurityException) {
            false
        }
        if (!started) {
            setErrorState(BikeComputerBridgeState.Error("Failed to register GATT service"), "Failed to register BLE service")
        }
    }

    @SuppressLint("MissingPermission")
    private fun beginAdvertising() {
        if (!wantsBroadcast) return
        val advertiser = bleAdvertiser ?: run {
            setErrorState(BikeComputerBridgeState.Unsupported, "BLE advertising unavailable")
            return
        }
        if (!hasAdvertisePermission()) {
            setErrorState(BikeComputerBridgeState.Unauthorized, "Bluetooth advertise permission required")
            return
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setConnectable(true)
            .setTimeout(0)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .build()

        val dataBuilder = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(FtmsUuids.CPS_SERVICE))
            .addServiceUuid(ParcelUuid(CscUuids.SERVICE))
        if (_state.value.broadcastHeartRate) {
            dataBuilder.addServiceUuid(ParcelUuid(HrmUuids.HEART_RATE_SERVICE))
        }

        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .build()

        try {
            advertiser.startAdvertising(settings, dataBuilder.build(), scanResponse, advertiseCallback)
            isAdvertisingActive = true
        } catch (_: SecurityException) {
            setErrorState(BikeComputerBridgeState.Unauthorized, "Bluetooth advertise permission denied")
        } catch (e: IllegalStateException) {
            setErrorState(BikeComputerBridgeState.Error(e.message ?: "Advertising failed"), e.message ?: "Advertising failed")
        }
    }

    // MARK: - Telemetry Streaming

    @SuppressLint("MissingPermission")
    fun updateTelemetry(
        powerWatts: Int,
        cadenceRPM: Double,
        speedMPS: Double,
        heartRateBPM: Int?,
        leftRightBalancePercent: Double? = null,
        wheelCircumferenceMM: Int = 2105
    ) {
        val current = _state.value
        if (!wantsBroadcast || !current.bridgeState.isActive) return
        val server = gattServer ?: return
        if (!hasConnectPermission()) return

        val now = System.currentTimeMillis()
        val dt = lastUpdateMillis?.let { ((now - it) / 1000.0).coerceIn(0.0, 5.0) } ?: 0.0
        lastUpdateMillis = now

        val wheelCircumferenceMeters = max(0.5, wheelCircumferenceMM / 1000.0)
        if (dt > 0.0) {
            if (speedMPS > 0.05) {
                wheelRevAccumulator += (speedMPS * dt) / wheelCircumferenceMeters
                wheelTimeSinceEvent += dt
                val wholeWheel = wheelRevAccumulator.toLong()
                if (wholeWheel > 0L) {
                    wheelRevAccumulator -= wholeWheel.toDouble()
                    wheelRevsTotal = (wheelRevsTotal + wholeWheel) and 0xFFFF_FFFFL
                    val eventDeltaTicks = (wheelTimeSinceEvent * 1024.0).roundToInt()
                    wheelEventTime1024 = (wheelEventTime1024 + eventDeltaTicks) and 0xFFFF
                    wheelTimeSinceEvent = 0.0
                }
            } else {
                wheelTimeSinceEvent = 0.0
            }

            if (cadenceRPM > 0.5) {
                crankRevAccumulator += (cadenceRPM / 60.0) * dt
                crankTimeSinceEvent += dt
                val wholeCrank = min(0xFFFF.toDouble(), crankRevAccumulator).toInt()
                if (wholeCrank > 0) {
                    crankRevAccumulator -= wholeCrank.toDouble()
                    crankRevsTotal = (crankRevsTotal + wholeCrank) and 0xFFFF
                    val eventDeltaTicks = (crankTimeSinceEvent * 1024.0).roundToInt()
                    crankEventTime1024 = (crankEventTime1024 + eventDeltaTicks) and 0xFFFF
                    crankTimeSinceEvent = 0.0
                }
            } else {
                crankTimeSinceEvent = 0.0
            }
        }

        var sentThisTick = 0

        cpsMeasurementChar?.let { cpsChar ->
            val targets = subscribedDevicesByChar[FtmsUuids.CYCLING_POWER_MEASUREMENT]
            if (!targets.isNullOrEmpty()) {
                val packet = encodeCyclingPowerPacket(
                    watts = powerWatts,
                    leftRightBalancePercent = leftRightBalancePercent,
                    crankRevolutions = crankRevsTotal,
                    crankEventTime1024 = crankEventTime1024
                )
                sentThisTick += notifySubscribedDevices(server, cpsChar, targets, packet)
            }
        }

        cscMeasurementChar?.let { cscChar ->
            val targets = subscribedDevicesByChar[CscUuids.MEASUREMENT]
            if (!targets.isNullOrEmpty()) {
                val packet = encodeCscPacket(
                    wheelRevolutions = wheelRevsTotal,
                    wheelEventTime1024 = wheelEventTime1024,
                    crankRevolutions = crankRevsTotal,
                    crankEventTime1024 = crankEventTime1024
                )
                sentThisTick += notifySubscribedDevices(server, cscChar, targets, packet)
            }
        }

        if (current.broadcastHeartRate && heartRateBPM != null && heartRateBPM > 0) {
            hrMeasurementChar?.let { hrChar ->
                val targets = subscribedDevicesByChar[HrmUuids.HEART_RATE_MEASUREMENT]
                if (!targets.isNullOrEmpty()) {
                    val packet = encodeHeartRatePacket(heartRateBPM)
                    sentThisTick += notifySubscribedDevices(server, hrChar, targets, packet)
                }
            }
        }

        if (sentThisTick > 0) {
            _state.update { it.copy(packetsSent = it.packetsSent + sentThisTick) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun notifySubscribedDevices(
        server: BluetoothGattServer,
        characteristic: BluetoothGattCharacteristic,
        addresses: Set<String>,
        payload: ByteArray
    ): Int {
        var sent = 0
        for (addr in addresses) {
            val device = connectedDevicesByAddress[addr] ?: continue
            val ok = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    server.notifyCharacteristicChanged(device, characteristic, false, payload) ==
                        BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    characteristic.value = payload
                    @Suppress("DEPRECATION")
                    server.notifyCharacteristicChanged(device, characteristic, false)
                }
            } catch (_: SecurityException) {
                false
            }
            if (ok) sent += 1
        }
        return sent
    }

    private fun refreshSubscriberState() {
        val unique = mutableSetOf<String>()
        for (set in subscribedDevicesByChar.values) {
            unique.addAll(set)
        }
        val count = unique.size
        if (wantsBroadcast) {
            val nextState = if (count > 0) BikeComputerBridgeState.Streaming else BikeComputerBridgeState.Advertising
            val message = if (count > 0) {
                val noun = if (count == 1) "computer" else "computers"
                "Streaming to $count bike $noun"
            } else {
                "Advertising as \"${_state.value.broadcastName}\""
            }
            _state.update {
                it.copy(
                    subscriberCount = count,
                    bridgeState = nextState,
                    statusMessage = message
                )
            }
        }
    }

    // MARK: - Callbacks

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            scope.launch {
                if (wantsBroadcast) {
                    refreshSubscriberState()
                }
            }
        }

        override fun onStartFailure(errorCode: Int) {
            scope.launch {
                isAdvertisingActive = false
                setErrorState(
                    BikeComputerBridgeState.Error("Advertising failed (code $errorCode)"),
                    "Advertising failed (code $errorCode)"
                )
            }
        }
    }

    private val gattServerCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            scope.launch {
                if (!wantsBroadcast) return@launch
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    setErrorState(
                        BikeComputerBridgeState.Error("Failed to add service (status $status)"),
                        "Failed to add BLE service (status $status)"
                    )
                    return@launch
                }
                addNextPendingService()
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            scope.launch {
                val addr = device.address
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connectedDevicesByAddress[addr] = device
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    connectedDevicesByAddress.remove(addr)
                    for (set in subscribedDevicesByChar.values) {
                        set.remove(addr)
                    }
                    refreshSubscriberState()
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic
        ) {
            val server = gattServer ?: return
            if (!hasConnectPermission()) return
            val fullValue: ByteArray = when (characteristic.uuid) {
                // Bit 0 = Pedal Power Balance Supported, Bit 3 = Crank Revolution Data Supported
                FtmsUuids.CPS_FEATURE -> byteArrayOf(0x09, 0x00, 0x00, 0x00)
                // Sensor Location = 13 (Rear Hub)
                FtmsUuids.SENSOR_LOCATION -> byteArrayOf(0x0D)
                // Bit 0 = Wheel Revolution Data, Bit 1 = Crank Revolution Data
                CscUuids.FEATURE -> byteArrayOf(0x03, 0x00)
                // Body Sensor Location = 1 (Chest)
                HrmUuids.BODY_SENSOR_LOCATION -> byteArrayOf(0x01)
                else -> byteArrayOf()
            }
            val slice = if (offset in fullValue.indices) {
                fullValue.copyOfRange(offset, fullValue.size)
            } else {
                byteArrayOf()
            }
            try {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
            } catch (_: SecurityException) {
                // Ignored
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            descriptor: BluetoothGattDescriptor
        ) {
            val server = gattServer ?: return
            if (!hasConnectPermission()) return
            val charUuid = descriptor.characteristic?.uuid
            val enabled = charUuid != null && subscribedDevicesByChar[charUuid]?.contains(device.address) == true
            val value = if (enabled) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            }
            try {
                server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, value)
            } catch (_: SecurityException) {
                // Ignored
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            val server = gattServer ?: return
            val charUuid = descriptor.characteristic?.uuid
            if (descriptor.uuid == FtmsUuids.CCCD && charUuid != null && value != null) {
                val enableNotify = value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ||
                    value.contentEquals(BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
                scope.launch {
                    val set = subscribedDevicesByChar.getOrPut(charUuid) { mutableSetOf() }
                    if (enableNotify) {
                        connectedDevicesByAddress[device.address] = device
                        set.add(device.address)
                    } else {
                        set.remove(device.address)
                    }
                    refreshSubscriberState()
                }
            }
            if (responseNeeded && hasConnectPermission()) {
                try {
                    server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, value)
                } catch (_: SecurityException) {
                    // Ignored
                }
            }
        }
    }

    // MARK: - Pure-Kotlin GATT Packet Encoders

    companion object {
        /**
         * Encodes a Bluetooth SIG Cycling Power Measurement (0x2A63) packet.
         * - Bit 0 (0x0001): Pedal Power Balance present (uint8, 0.5% resolution)
         * - Bit 5 (0x0020): Crank Revolution Data present (uint16 LE revs + uint16 LE 1/1024s time)
         */
        fun encodeCyclingPowerPacket(
            watts: Int,
            leftRightBalancePercent: Double? = null,
            crankRevolutions: Int? = null,
            crankEventTime1024: Int? = null
        ): ByteArray {
            var flags = 0
            if (leftRightBalancePercent != null) flags = flags or 0x0001
            val includeCrank = crankRevolutions != null && crankEventTime1024 != null
            if (includeCrank) flags = flags or 0x0020

            val size = 4 + (if (leftRightBalancePercent != null) 1 else 0) + (if (includeCrank) 4 else 0)
            val out = ByteArray(size)
            var offset = 0
            out[offset++] = (flags and 0xFF).toByte()
            out[offset++] = ((flags ushr 8) and 0xFF).toByte()

            val clampedPower = watts.coerceIn(0, Short.MAX_VALUE.toInt())
            out[offset++] = (clampedPower and 0xFF).toByte()
            out[offset++] = ((clampedPower ushr 8) and 0xFF).toByte()

            if (leftRightBalancePercent != null) {
                val raw = (leftRightBalancePercent * 2.0).roundToInt().coerceIn(0, 200)
                out[offset++] = raw.toByte()
            }

            if (crankRevolutions != null && crankEventTime1024 != null) {
                out[offset++] = (crankRevolutions and 0xFF).toByte()
                out[offset++] = ((crankRevolutions ushr 8) and 0xFF).toByte()
                out[offset++] = (crankEventTime1024 and 0xFF).toByte()
                out[offset] = ((crankEventTime1024 ushr 8) and 0xFF).toByte()
            }
            return out
        }

        /**
         * Encodes a Bluetooth SIG Cycling Speed and Cadence Measurement (0x2A5B) packet.
         * - Bit 0 (0x01): Wheel Revolution Data present (uint32 LE revs + uint16 LE 1/1024s time)
         * - Bit 1 (0x02): Crank Revolution Data present (uint16 LE revs + uint16 LE 1/1024s time)
         */
        fun encodeCscPacket(
            wheelRevolutions: Long?,
            wheelEventTime1024: Int?,
            crankRevolutions: Int?,
            crankEventTime1024: Int?
        ): ByteArray {
            val includeWheel = wheelRevolutions != null && wheelEventTime1024 != null
            val includeCrank = crankRevolutions != null && crankEventTime1024 != null
            var flags = 0
            if (includeWheel) flags = flags or 0x01
            if (includeCrank) flags = flags or 0x02

            val size = 1 + (if (includeWheel) 6 else 0) + (if (includeCrank) 4 else 0)
            val out = ByteArray(size)
            var offset = 0
            out[offset++] = flags.toByte()

            if (wheelRevolutions != null && wheelEventTime1024 != null) {
                val wRevs = wheelRevolutions and 0xFFFF_FFFFL
                out[offset++] = (wRevs and 0xFFL).toByte()
                out[offset++] = ((wRevs ushr 8) and 0xFFL).toByte()
                out[offset++] = ((wRevs ushr 16) and 0xFFL).toByte()
                out[offset++] = ((wRevs ushr 24) and 0xFFL).toByte()
                out[offset++] = (wheelEventTime1024 and 0xFF).toByte()
                out[offset++] = ((wheelEventTime1024 ushr 8) and 0xFF).toByte()
            }

            if (crankRevolutions != null && crankEventTime1024 != null) {
                out[offset++] = (crankRevolutions and 0xFF).toByte()
                out[offset++] = ((crankRevolutions ushr 8) and 0xFF).toByte()
                out[offset++] = (crankEventTime1024 and 0xFF).toByte()
                out[offset] = ((crankEventTime1024 ushr 8) and 0xFF).toByte()
            }
            return out
        }

        /**
         * Encodes a Bluetooth SIG Heart Rate Measurement (0x2A37) packet.
         * Uses uint8 format for BPM <= 255, uint16 LE format otherwise.
         */
        fun encodeHeartRatePacket(bpm: Int): ByteArray {
            val clamped = bpm.coerceIn(0, 65_535)
            return if (clamped <= 255) {
                byteArrayOf(0x00, clamped.toByte())
            } else {
                byteArrayOf(
                    0x01,
                    (clamped and 0xFF).toByte(),
                    ((clamped ushr 8) and 0xFF).toByte()
                )
            }
        }
    }
}
