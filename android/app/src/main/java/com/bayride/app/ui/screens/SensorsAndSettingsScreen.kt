package com.bayride.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SensorsOff
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bayride.app.bluetooth.BikeSimulator
import com.bayride.app.bluetooth.DeviceCatalog
import com.bayride.app.bluetooth.SimulatorHardwarePreset
import com.bayride.app.bluetooth.protocols.VirtualPowerLibrary
import com.bayride.app.contracts.BayRideUiDependencies
import com.bayride.app.contracts.BleEcosystemUiSnapshot
import com.bayride.app.contracts.BluetoothUiState
import com.bayride.app.model.BluetoothAvailability
import com.bayride.app.model.ConnectedDeviceInfo
import com.bayride.app.model.DeviceCategory
import com.bayride.app.model.DiscoveredSensor
import com.bayride.app.model.HeadwindControlMode
import com.bayride.app.model.RiderProfile
import com.bayride.app.model.SensorConnectionState
import com.bayride.app.model.SensorSlot
import com.bayride.app.model.TacxRoadSurfacePattern
import com.bayride.app.model.UnitSystem
import com.bayride.app.model.WheelCircumferencePreset
import com.bayride.app.ui.theme.BayRideColors
import com.bayride.app.world3d.CockpitViewMode
import com.bayride.app.world3d.WorldAtmosphere
import com.bayride.app.world3d.WorldCameraPreset
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private enum class ScanCategoryFilter(val label: String) {
    ALL("All"),
    BIKES_TRAINERS("Bikes & Trainers"),
    POWER("Power"),
    SPEED_CADENCE("Speed/Cadence"),
    HRM("HRM"),
    COMPUTERS("Computers"),
    ACCESSORIES("Accessories");

    fun matches(sensor: DiscoveredSensor): Boolean = when (this) {
        ALL -> true
        BIKES_TRAINERS -> sensor.category == DeviceCategory.smartBike ||
            sensor.category == DeviceCategory.smartTrainer ||
            sensor.category == DeviceCategory.classicTrainer
        POWER -> sensor.category == DeviceCategory.powerMeter
        SPEED_CADENCE -> sensor.category == DeviceCategory.speedCadence
        HRM -> sensor.category == DeviceCategory.heartRateMonitor
        COMPUTERS -> sensor.category == DeviceCategory.bikeComputer
        ACCESSORIES -> sensor.category == DeviceCategory.accessory
    }
}

private val PRIMARY_SLOTS = listOf(
    SensorSlot.controllableTrainer,
    SensorSlot.powerMeter,
    SensorSlot.cadenceSensor,
    SensorSlot.speedSensor,
    SensorSlot.heartRateMonitor,
    SensorSlot.accessory,
    SensorSlot.bikeComputer
)

private val ROAD_FEEL_QUICK_PATTERNS = listOf(
    TacxRoadSurfacePattern.off,
    TacxRoadSurfacePattern.cobblestonesSoft,
    TacxRoadSurfacePattern.gravel,
    TacxRoadSurfacePattern.woodenBoards
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SensorsAndSettingsScreen(
    deps: BayRideUiDependencies,
    onOpenDeviceCatalog: () -> Unit = { deps.setSelectedTab(4) }
) {
    val profile by deps.profile.collectAsStateWithLifecycle()
    val bluetooth by deps.bluetooth.state.collectAsStateWithLifecycle()
    val eco by deps.bleEcosystem.collectAsStateWithLifecycle()
    val bridge by deps.bridgeState.collectAsStateWithLifecycle()
    val simulator by deps.simulator.state.collectAsStateWithLifecycle()
    val activePresetId by deps.activeSimulatorPresetId.collectAsStateWithLifecycle()
    val simRoadSurface by deps.simulatorRoadSurface.collectAsStateWithLifecycle()
    val health by deps.healthService.state.collectAsStateWithLifecycle()
    val strava by deps.stravaService.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var selectedScanFilter by remember { mutableStateOf(ScanCategoryFilter.ALL) }
    var presetMenuExpanded by remember { mutableStateOf(false) }
    var wheelMenuExpanded by remember { mutableStateOf(false) }
    var curveMenuExpanded by remember { mutableStateOf(false) }
    var manualResistancePercent by remember { mutableFloatStateOf(25f) }
    var bridgeNameInput by remember(bridge.broadcastName) { mutableStateOf(bridge.broadcastName) }
    var stravaClientId by remember(strava.clientId) { mutableStateOf(strava.clientId) }
    var stravaClientSecret by remember(strava.clientSecret) { mutableStateOf(strava.clientSecret) }
    var isConnectingStrava by remember { mutableStateOf(false) }
    var isEstimatingFtp by remember { mutableStateOf(false) }
    var alertMessage by remember { mutableStateOf<String?>(null) }

    val activePreset = remember(activePresetId) {
        BikeSimulator.presets.firstOrNull { it.id == activePresetId } ?: BikeSimulator.presets.first()
    }
    val brandCount = remember { DeviceCatalog.allProfiles.map { it.brand }.toSet().size }
    val hasFanAccessory = remember(eco.connectedDevices) {
        eco.connectedDevices.values.any { it.capabilities.supportsFanControl }
    }
    val activeSlots = remember(eco.connectedDevices, eco.slotStates, bluetooth.bikeState, bluetooth.hrmState) {
        PRIMARY_SLOTS.filter { slot ->
            eco.connectedDevices.containsKey(slot) ||
                (eco.slotStates[slot] != null && eco.slotStates[slot] != SensorConnectionState.Disconnected) ||
                (slot == SensorSlot.controllableTrainer && bluetooth.bikeState.isConnected) ||
                (slot == SensorSlot.heartRateMonitor && bluetooth.hrmState.isConnected)
        }
    }
    val filteredDiscoveredSensors = remember(eco.discoveredSensors, bluetooth.discoveredBikes, bluetooth.discoveredHrms, selectedScanFilter) {
        val base = eco.discoveredSensors.ifEmpty {
            bluetooth.discoveredBikes + bluetooth.discoveredHrms
        }
        base.filter { selectedScanFilter.matches(it) }.sortedByDescending { it.rssi }
    }

    LaunchedEffect(strava.isConnected, strava.statusMessage) {
        isConnectingStrava = false
    }

    LaunchedEffect(Unit) {
        deps.healthService.refreshStatus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BayRideColors.BackgroundBrush)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            text = "Sensors & Settings",
            color = BayRideColors.TextPrimary,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp)
        )

        // 0. Hardware Directory (Supported Devices)
        SettingsSection(header = "HARDWARE DIRECTORY") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenDeviceCatalog)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(BayRideColors.Cyan.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sensors,
                        contentDescription = null,
                        tint = BayRideColors.Cyan,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${DeviceCatalog.allProfiles.size} Supported Devices",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Browse $brandCount brands across ${DeviceCategory.entries.size} categories • Smart bikes, trainers, sensors & accessories",
                        color = BayRideColors.TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Open device catalog",
                    tint = BayRideColors.TextSecondary
                )
            }
        }

        // 1. Virtual Simulator Mode (7 hardware presets)
        SettingsSection(
            header = "VIRTUAL SIMULATOR MODE",
            footer = "Turn this off when riding physical hardware. BayRide automatically falls back to Simulator mode if no power source is connected."
        ) {
            SettingsToggleRow(
                title = "Use Virtual Bike Simulator",
                checked = simulator.isEnabled,
                onCheckedChange = { deps.simulator.setEnabled(it) }
            )
            if (simulator.isEnabled) {
                SectionDivider()
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .clickable { presetMenuExpanded = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Hardware Preset",
                                color = BayRideColors.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${activePreset.manufacturer} ${activePreset.model}",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = "Select preset",
                            tint = BayRideColors.Cyan
                        )
                    }
                    DropdownMenu(
                        expanded = presetMenuExpanded,
                        onDismissRequest = { presetMenuExpanded = false },
                        containerColor = BayRideColors.SheetBg
                    ) {
                        BikeSimulator.presets.forEach { preset ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "${preset.manufacturer} ${preset.model}",
                                        color = if (preset.id == activePresetId) BayRideColors.Cyan else Color.White,
                                        fontWeight = if (preset.id == activePresetId) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = {
                                    presetMenuExpanded = false
                                    deps.setSimulatorPresetId(preset.id)
                                    deps.updateProfile(profile.copy(simulatorPresetId = preset.id))
                                }
                            )
                        }
                    }
                }

                SimulatorPresetSummary(preset = activePreset)

                SectionDivider()
                SettingsSliderRow(
                    title = "Default Power",
                    valueLabel = "${simulator.targetSimulatedPowerWatts.roundToInt()} W",
                    value = simulator.targetSimulatedPowerWatts.toFloat(),
                    range = 0f..500f,
                    steps = 99,
                    accent = BayRideColors.Cyan,
                    onValueChange = { raw ->
                        val snapped = (raw / 5f).roundToInt() * 5.0
                        deps.simulator.setTargetSimulatedPowerWatts(snapped)
                    }
                )
                SectionDivider()
                SettingsSliderRow(
                    title = "Default Cadence",
                    valueLabel = "${simulator.targetSimulatedCadenceRPM.roundToInt()} rpm",
                    value = simulator.targetSimulatedCadenceRPM.toFloat(),
                    range = 50f..115f,
                    steps = 64,
                    accent = BayRideColors.Cyan,
                    onValueChange = { raw ->
                        deps.simulator.setTargetSimulatedCadenceRPM(raw.roundToInt().toDouble())
                    }
                )
            }
        }

        // 2. Multi-Slot Connected Sensors Dashboard
        val connectedHeaderSuffix = if (eco.hasAnyPowerSource && eco.activeProtocolBadge.isNotBlank()) {
            " • ACTIVE: ${eco.activeProtocolBadge}"
        } else {
            ""
        }
        SettingsSection(
            header = "CONNECTED SENSORS$connectedHeaderSuffix",
            footer = "Power source: ${eco.powerSourceLabel} • ${bluetooth.lastControlMessage}"
        ) {
            if (activeSlots.isEmpty()) {
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SensorsOff,
                        contentDescription = null,
                        tint = BayRideColors.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "No Physical Sensors Connected",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Scan below to pair a smart bike, trainer, power meter, speed/cadence sensor, HRM, or accessory.",
                            color = BayRideColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            } else {
                activeSlots.forEachIndexed { idx, slot ->
                    if (idx > 0) SectionDivider()
                    ConnectedSlotRow(
                        slot = slot,
                        info = eco.connectedDevices[slot],
                        slotState = eco.slotStates[slot]
                            ?: if (eco.connectedDevices.containsKey(slot)) SensorConnectionState.Ready
                            else when (slot) {
                                SensorSlot.controllableTrainer -> bluetooth.bikeState
                                SensorSlot.heartRateMonitor -> bluetooth.hrmState
                                else -> SensorConnectionState.Disconnected
                            },
                        profile = profile,
                        bluetooth = bluetooth,
                        eco = eco,
                        bridgeLabel = bridge.statusLabel,
                        manualResistancePercent = manualResistancePercent,
                        onManualResistanceChange = { manualResistancePercent = it },
                        onCommitResistance = { deps.setResistanceLevel(it.toDouble()) },
                        onCalibrate = deps.calibratePowerMeter,
                        onHeadwindModeChange = { mode ->
                            deps.updateProfile(profile.copy(headwindMode = mode))
                            deps.setHeadwindMode(mode)
                        },
                        onHeadwindSpeedChange = { deps.setHeadwindSpeed(it) },
                        onDisconnect = { deps.disconnectSlot(slot) }
                    )
                }

                if (eco.connectedDevices.size >= 2) {
                    SectionDivider()
                    OutlinedButton(
                        onClick = deps.disconnectAllSensors,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, BayRideColors.Red.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = BayRideColors.Red,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Disconnect All Sensors", color = BayRideColors.Red, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 3. Unified Multi-Protocol BLE Scanner
        SettingsSection(header = "MULTI-PROTOCOL BLE SCANNER") {
            if (bluetooth.availability == BluetoothAvailability.Unauthorized) {
                Button(
                    onClick = deps.requestBlePermissions,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BayRideColors.Cyan,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(text = "Grant BLE Permissions", fontWeight = FontWeight.Bold)
                }
                SectionDivider()
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = bluetooth.availability == BluetoothAvailability.PoweredOn) {
                        if (bluetooth.isScanning) {
                            deps.bluetooth.stopScanning()
                        } else {
                            deps.bluetooth.startScanning()
                        }
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val scanEnabled = bluetooth.availability == BluetoothAvailability.PoweredOn
                val tint = when {
                    !scanEnabled -> BayRideColors.TextSecondary
                    bluetooth.isScanning -> BayRideColors.Red
                    else -> BayRideColors.Cyan
                }
                Icon(
                    imageVector = if (bluetooth.isScanning) {
                        Icons.Rounded.StopCircle
                    } else {
                        Icons.AutoMirrored.Rounded.BluetoothSearching
                    },
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = if (bluetooth.isScanning) "Stop Scanning" else "Scan for Cycling Devices",
                    color = tint,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (bluetooth.isScanning) {
                    CircularProgressIndicator(
                        color = BayRideColors.Cyan,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            SectionDivider()
            SettingsToggleRow(
                title = "Broad Scan (All BLE)",
                checked = eco.scanAllBleDevices,
                onCheckedChange = deps.setScanAllBleDevices
            )

            if (bluetooth.availability != BluetoothAvailability.PoweredOn) {
                Text(
                    text = "Bluetooth status: ${bleAvailabilityLabel(bluetooth.availability)}",
                    color = BayRideColors.Orange,
                    fontSize = 12.sp
                )
            }

            // Scan category filter chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScanCategoryFilter.entries.forEach { filter ->
                    val isSelected = selectedScanFilter == filter
                    Surface(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { selectedScanFilter = filter },
                        shape = CircleShape,
                        color = if (isSelected) BayRideColors.Cyan else Color.White.copy(alpha = 0.08f)
                    ) {
                        Text(
                            text = filter.label,
                            color = if (isSelected) Color.Black else Color.White.copy(alpha = 0.88f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (filteredDiscoveredSensors.isEmpty()) {
                Text(
                    text = if (bluetooth.isScanning) {
                        "Searching nearby BLE devices…"
                    } else {
                        "Tap Scan to discover FTMS, ANT+ FE-C, Echelon, CPS, CSC, HRM, PM5, Keiser, Di2/AXS, Radar, SmO2 & cycling accessories."
                    },
                    color = BayRideColors.TextSecondary,
                    fontSize = 12.sp
                )
            } else {
                filteredDiscoveredSensors.forEach { sensor ->
                    SectionDivider()
                    DiscoveredSensorRow(
                        sensor = sensor,
                        onPair = { targetSlot ->
                            if (targetSlot == SensorSlot.controllableTrainer ||
                                targetSlot == SensorSlot.powerMeter ||
                                targetSlot == SensorSlot.speedSensor
                            ) {
                                deps.simulator.setEnabled(false)
                            }
                            deps.connectSensorToSlot(sensor.id, targetSlot)
                        }
                    )
                }
            }
        }

        // 4. Bike Computer Integration (BLE Bridge Peripheral)
        SettingsSection(
            header = "BIKE COMPUTER INTEGRATION",
            footer = "Broadcasts standard BLE Power (CPS), Speed/Cadence (CSC), and optional Heart Rate so Garmin Edge, Wahoo ELEMNT, Hammerhead Karoo, Coros Dura, and Bryton head units can pair directly."
        ) {
            SettingsToggleRow(
                title = "Enable BLE Sensor Bridge",
                checked = bridge.isEnabled,
                onCheckedChange = { enabled ->
                    deps.updateProfile(profile.copy(enableBikeComputerBridge = enabled))
                    deps.setBridgeEnabled(enabled)
                }
            )
            SectionDivider()
            OutlinedTextField(
                value = bridgeNameInput,
                onValueChange = {
                    bridgeNameInput = it
                    deps.setBridgeBroadcastName(it)
                },
                label = { Text("Broadcast Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BayRideColors.Cyan,
                    unfocusedBorderColor = BayRideColors.HairlineBorder,
                    focusedTextColor = BayRideColors.TextPrimary,
                    unfocusedTextColor = BayRideColors.TextPrimary,
                    focusedLabelColor = BayRideColors.Cyan,
                    unfocusedLabelColor = BayRideColors.TextSecondary,
                    cursorColor = BayRideColors.Cyan
                )
            )
            SettingsToggleRow(
                title = "Broadcast Heart Rate",
                checked = bridge.broadcastHeartRate,
                onCheckedChange = deps.setBridgeBroadcastHeartRate
            )
            SectionDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (bridge.isActive) BayRideColors.Green else BayRideColors.TextSecondary)
                        )
                        Text(
                            text = bridge.statusLabel,
                            color = if (bridge.isActive) BayRideColors.Green else BayRideColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = bridge.statusMessage,
                        color = BayRideColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${bridge.subscriberCount} connected",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${bridge.packetsSent} packets",
                        color = BayRideColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // 5. Sensor & Calibration Settings
        val selectedCurve = remember(profile.classicTrainerCurveId) {
            VirtualPowerLibrary.curve(profile.classicTrainerCurveId)
        }
        SettingsSection(
            header = "SENSOR & CALIBRATION SETTINGS",
            footer = selectedCurve.description
        ) {
            SettingsToggleRow(
                title = "PowerMatch (Prefer Power Meter)",
                checked = profile.preferPowerMeterSource,
                onCheckedChange = { deps.updateProfile(profile.copy(preferPowerMeterSource = it)) }
            )

            SectionDivider()
            val selectedWheel = WheelCircumferencePreset.presets.firstOrNull {
                it.millimeters == profile.wheelCircumferenceMM
            }
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { wheelMenuExpanded = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Wheel Circumference", color = BayRideColors.TextSecondary, fontSize = 11.sp)
                        Text(
                            text = selectedWheel?.let { "${it.label} (${it.millimeters} mm)" }
                                ?: "${profile.wheelCircumferenceMM} mm",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = BayRideColors.Cyan)
                }
                DropdownMenu(
                    expanded = wheelMenuExpanded,
                    onDismissRequest = { wheelMenuExpanded = false },
                    containerColor = BayRideColors.SheetBg
                ) {
                    WheelCircumferencePreset.presets.forEach { preset ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${preset.label} (${preset.millimeters} mm)",
                                    color = if (preset.millimeters == profile.wheelCircumferenceMM) BayRideColors.Cyan else Color.White
                                )
                            },
                            onClick = {
                                wheelMenuExpanded = false
                                deps.updateProfile(profile.copy(wheelCircumferenceMM = preset.millimeters))
                            }
                        )
                    }
                }
            }

            SectionDivider()
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { curveMenuExpanded = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Classic Trainer Power Curve", color = BayRideColors.TextSecondary, fontSize = 11.sp)
                        Text(
                            text = "${selectedCurve.brand} ${selectedCurve.name}",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = BayRideColors.Cyan)
                }
                DropdownMenu(
                    expanded = curveMenuExpanded,
                    onDismissRequest = { curveMenuExpanded = false },
                    containerColor = BayRideColors.SheetBg
                ) {
                    VirtualPowerLibrary.allCurves.forEach { curve ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "${curve.brand} ${curve.name}",
                                    color = if (curve.id == profile.classicTrainerCurveId) BayRideColors.Cyan else Color.White
                                )
                            },
                            onClick = {
                                curveMenuExpanded = false
                                deps.updateProfile(profile.copy(classicTrainerCurveId = curve.id))
                            }
                        )
                    }
                }
            }

            if (hasFanAccessory || eco.fanSpeedPercent > 0) {
                SectionDivider()
                HeadwindModeRow(
                    selectedMode = profile.headwindMode,
                    onSelectMode = { mode ->
                        deps.updateProfile(profile.copy(headwindMode = mode))
                        deps.setHeadwindMode(mode)
                    }
                )
            }

            SectionDivider()
            SettingsToggleRow(
                title = "Tacx NEO Road Feel",
                checked = profile.roadFeelEnabled,
                onCheckedChange = { deps.updateProfile(profile.copy(roadFeelEnabled = it)) }
            )

            if (profile.roadFeelEnabled) {
                SettingsSliderRow(
                    title = "Road Feel Intensity",
                    valueLabel = "${(profile.roadFeelIntensity * 100.0).roundToInt()}%",
                    value = profile.roadFeelIntensity.toFloat(),
                    range = 0f..1f,
                    steps = 19,
                    accent = BayRideColors.Orange,
                    onValueChange = { raw ->
                        val snapped = ((raw * 20f).roundToInt() / 20.0).coerceIn(0.0, 1.0)
                        deps.updateProfile(profile.copy(roadFeelIntensity = snapped))
                    }
                )
            }

            val simSupportsRoadFeel = simulator.isEnabled && activePreset.supportsRoadFeel
            if (eco.supportsRoadFeel || simSupportsRoadFeel) {
                val activePattern = if (simSupportsRoadFeel) simRoadSurface else eco.activeRoadSurfacePattern
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Quick-Test Surface",
                        color = BayRideColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ROAD_FEEL_QUICK_PATTERNS.forEach { pattern ->
                            val isSelected = activePattern == pattern
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .clickable {
                                        val intensity = (profile.roadFeelIntensity * 100.0).roundToInt()
                                        if (simSupportsRoadFeel) {
                                            deps.applySimulatorRoadSurface(pattern, intensity)
                                        } else {
                                            deps.setRoadSurface(pattern, intensity)
                                        }
                                    },
                                shape = CircleShape,
                                color = if (isSelected) BayRideColors.Orange else Color.White.copy(alpha = 0.08f)
                            ) {
                                Text(
                                    text = pattern.shortName,
                                    color = if (isSelected) Color.Black else Color.White.copy(alpha = 0.88f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. Rider & Bike Profile
        SettingsSection(header = "RIDER & BIKE PROFILE") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Units",
                    color = BayRideColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UnitSystem.entries.forEach { unit ->
                        val isSelected = profile.unitSystem == unit
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    deps.updateProfile(profile.copy(unitSystem = unit))
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                BayRideColors.Cyan.copy(alpha = 0.20f)
                            } else {
                                Color.White.copy(alpha = 0.06f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) BayRideColors.Cyan else Color.White.copy(alpha = 0.12f)
                            )
                        ) {
                            Text(
                                text = if (unit == UnitSystem.imperial) "Imperial (mi, ft)" else "Metric (km, m)",
                                color = if (isSelected) BayRideColors.Cyan else BayRideColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                            )
                        }
                    }
                }
            }

            SectionDivider()
            SettingsStepperRow(
                title = "FTP",
                valueLabel = "${profile.ftpWatts} W",
                valueColor = BayRideColors.Cyan,
                onDecrement = {
                    deps.updateProfile(profile.copy(ftpWatts = (profile.ftpWatts - 5).coerceIn(80, 550)))
                },
                onIncrement = {
                    deps.updateProfile(profile.copy(ftpWatts = (profile.ftpWatts + 5).coerceIn(80, 550)))
                }
            )

            SectionDivider()
            SettingsStepperRow(
                title = "Max Heart Rate",
                valueLabel = "${profile.maxHeartRate} bpm",
                valueColor = BayRideColors.Pink,
                onDecrement = {
                    deps.updateProfile(profile.copy(maxHeartRate = (profile.maxHeartRate - 1).coerceIn(120, 220)))
                },
                onIncrement = {
                    deps.updateProfile(profile.copy(maxHeartRate = (profile.maxHeartRate + 1).coerceIn(120, 220)))
                }
            )

            SectionDivider()
            SettingsSliderRow(
                title = "Rider Weight",
                valueLabel = profile.formatWeightKg(profile.riderWeightKg),
                value = profile.riderWeightKg.toFloat(),
                range = 40f..125f,
                steps = 169,
                accent = BayRideColors.Cyan,
                onValueChange = { raw ->
                    val snapped = ((raw * 2f).roundToInt() / 2.0).coerceIn(40.0, 125.0)
                    deps.updateProfile(profile.copy(riderWeightKg = snapped))
                }
            )

            SectionDivider()
            SettingsSliderRow(
                title = "Trainer Difficulty (Tilt Feel)",
                valueLabel = "${(profile.trainerDifficulty * 100).roundToInt()}%",
                value = profile.trainerDifficulty.toFloat(),
                range = 0.25f..1.0f,
                steps = 14,
                accent = BayRideColors.Cyan,
                onValueChange = { raw ->
                    val snapped = ((raw * 20f).roundToInt() / 20.0).coerceIn(0.25, 1.0)
                    deps.updateProfile(profile.copy(trainerDifficulty = snapped))
                }
            )

            SectionDivider()
            SettingsSliderRow(
                title = "Downhill Grade Scale",
                valueLabel = "${(profile.downhillGradeScale * 100).roundToInt()}%",
                value = profile.downhillGradeScale.toFloat(),
                range = 0f..1.0f,
                steps = 9,
                accent = BayRideColors.Cyan,
                onValueChange = { raw ->
                    val snapped = ((raw * 10f).roundToInt() / 10.0).coerceIn(0.0, 1.0)
                    deps.updateProfile(profile.copy(downhillGradeScale = snapped))
                }
            )

            SectionDivider()
            SettingsToggleRow(
                title = "3-Second Power Smoothing",
                checked = profile.powerSmoothing3s,
                onCheckedChange = { deps.updateProfile(profile.copy(powerSmoothing3s = it)) }
            )
        }

        // 7. Health Connect Integration
        SettingsSection(header = "HEALTH CONNECT INTEGRATION") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MonitorHeart,
                    contentDescription = null,
                    tint = BayRideColors.Pink,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Health Connect",
                        color = BayRideColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = health.statusMessage,
                        color = if (health.isAuthorized) BayRideColors.Green else BayRideColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                if (health.isAvailable && !health.isAuthorized) {
                    Button(
                        onClick = deps.launchHealthPermissions,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BayRideColors.Pink,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(text = "Enable", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            SectionDivider()
            SettingsToggleRow(
                title = "Auto-Save Finished Rides",
                checked = profile.autoSaveHealth,
                onCheckedChange = { deps.updateProfile(profile.copy(autoSaveHealth = it)) }
            )

            SectionDivider()
            SettingsToggleRow(
                title = "Attach Bay Area GPS Route",
                checked = profile.attachVirtualRouteToHealth,
                onCheckedChange = { deps.updateProfile(profile.copy(attachVirtualRouteToHealth = it)) }
            )

            SectionDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !isEstimatingFtp && health.isAvailable && health.isAuthorized) {
                        scope.launch {
                            isEstimatingFtp = true
                            val ftp = deps.healthService.fetchLatestFTP()
                            if (ftp != null) {
                                deps.updateProfile(profile.copy(ftpWatts = ftp))
                                alertMessage = "Updated FTP to $ftp W from Health Connect."
                            } else {
                                alertMessage = "No FTP estimate available from Health Connect."
                            }
                            isEstimatingFtp = false
                        }
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Estimate FTP from Health Connect",
                    color = if (health.isAvailable && health.isAuthorized) BayRideColors.Cyan else BayRideColors.TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (isEstimatingFtp) {
                    CircularProgressIndicator(
                        color = BayRideColors.Cyan,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // 8. Strava OAuth & .FIT Upload
        SettingsSection(
            header = "STRAVA OAUTH & .FIT UPLOAD",
            footer = "In strava.com/settings/api, set Authorization Callback Domain to: bayride.app. Rides upload as binary .FIT files with GPS, power, cadence, heart rate, elevation, and connected device metadata."
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocalFireDepartment,
                    contentDescription = null,
                    tint = BayRideColors.Orange,
                    modifier = Modifier.size(28.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Strava",
                            color = BayRideColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (strava.isConnected && strava.isSubscriber) {
                            Surface(
                                shape = CircleShape,
                                color = BayRideColors.Orange.copy(alpha = 0.24f),
                                border = BorderStroke(1.dp, BayRideColors.Orange.copy(alpha = 0.7f))
                            ) {
                                Text(
                                    text = "PRO",
                                    color = BayRideColors.Orange,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.8.sp,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = strava.statusMessage,
                        color = if (strava.isConnected) BayRideColors.Green else BayRideColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                if (isConnectingStrava) {
                    CircularProgressIndicator(
                        color = BayRideColors.Orange,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else if (strava.isConnected) {
                    OutlinedButton(
                        onClick = { deps.stravaService.disconnect() },
                        border = BorderStroke(1.dp, BayRideColors.Red.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(text = "Disconnect", color = BayRideColors.Red, fontSize = 12.sp)
                    }
                } else {
                    Button(
                        onClick = {
                            isConnectingStrava = true
                            deps.stravaService.updateCredentials(stravaClientId.trim(), stravaClientSecret.trim())
                            deps.launchStravaOAuth()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BayRideColors.Orange,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(text = "Connect", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            SectionDivider()
            OutlinedTextField(
                value = stravaClientId,
                onValueChange = {
                    stravaClientId = it
                    deps.stravaService.updateCredentials(it.trim(), stravaClientSecret.trim())
                },
                label = { Text("Strava API Client ID") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BayRideColors.Orange,
                    unfocusedBorderColor = BayRideColors.HairlineBorder,
                    focusedTextColor = BayRideColors.TextPrimary,
                    unfocusedTextColor = BayRideColors.TextPrimary,
                    focusedLabelColor = BayRideColors.Orange,
                    unfocusedLabelColor = BayRideColors.TextSecondary,
                    cursorColor = BayRideColors.Orange
                )
            )

            OutlinedTextField(
                value = stravaClientSecret,
                onValueChange = {
                    stravaClientSecret = it
                    deps.stravaService.updateCredentials(stravaClientId.trim(), it.trim())
                },
                label = { Text("Strava API Client Secret") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BayRideColors.Orange,
                    unfocusedBorderColor = BayRideColors.HairlineBorder,
                    focusedTextColor = BayRideColors.TextPrimary,
                    unfocusedTextColor = BayRideColors.TextPrimary,
                    focusedLabelColor = BayRideColors.Orange,
                    unfocusedLabelColor = BayRideColors.TextSecondary,
                    cursorColor = BayRideColors.Orange
                )
            )

            SectionDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Activity Type",
                    color = BayRideColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "VirtualRide" to "Virtual Ride (Rec.)",
                        "Ride" to "Outdoor Ride"
                    ).forEach { (value, label) ->
                        val isSelected = profile.stravaSportType == value
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    deps.updateProfile(profile.copy(stravaSportType = value))
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                BayRideColors.Orange.copy(alpha = 0.22f)
                            } else {
                                Color.White.copy(alpha = 0.06f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) BayRideColors.Orange else Color.White.copy(alpha = 0.12f)
                            )
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) BayRideColors.Orange else BayRideColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                            )
                        }
                    }
                }
            }

            SectionDivider()
            SettingsToggleRow(
                title = "Auto-Upload Finished Rides",
                checked = profile.autoUploadStrava,
                onCheckedChange = { deps.updateProfile(profile.copy(autoUploadStrava = it)) }
            )

            if (strava.isConnected && strava.needsScopeUpgrade) {
                SectionDivider()
                Button(
                    onClick = { deps.launchStravaOAuth() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BayRideColors.Orange,
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "Upgrade Permissions for Segments & Routes",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (strava.isConnected) {
                SectionDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Starred Segments",
                            color = BayRideColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${strava.starredSegments.size} synced from Strava",
                            color = BayRideColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                deps.stravaService.fetchStarredSegments(forceRefresh = true)
                                    .onSuccess { list ->
                                        alertMessage = "Synced ${list.size} starred Strava segments."
                                    }
                                    .onFailure { err ->
                                        alertMessage = err.message ?: "Unable to sync starred segments."
                                    }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Sync", color = BayRideColors.Orange, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                SectionDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "7-Day Strava Cache",
                            color = BayRideColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${strava.cachedEntryCount} cached entries (auto-expires after 7 days)",
                            color = BayRideColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            deps.stravaService.clearSegmentCache()
                            alertMessage = "Strava segment & route cache cleared."
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Clear Strava Cache", color = BayRideColors.Orange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(
                text = "Strava segment details, streams, and routes are cached locally for up to 7 days and automatically wiped on disconnect. Shared .bayride-ghost files only contain local BayRide rides.",
                color = BayRideColors.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }

        // 9. 3D Cycling World Engine Settings
        SettingsSection(
            header = "3D CYCLING WORLD",
            footer = "Real-time 60fps OpenGL ES 3.0 3D cycling engine built from real USGS/AWS 3DEP elevation corridors and Bay Area landmarks. 100% offline with zero ongoing API costs."
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Default Cockpit Mode",
                    color = BayRideColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        CockpitViewMode.World3D to "3D World",
                        CockpitViewMode.Map3D to "3D Map"
                    ).forEach { (mode, label) ->
                        val isSelected = profile.preferredCockpitMode == mode
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    deps.updateProfile(profile.copy(preferredCockpitMode = mode))
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) BayRideColors.Cyan.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) BayRideColors.Cyan else Color.White.copy(alpha = 0.12f)
                            )
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) BayRideColors.Cyan else BayRideColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                            )
                        }
                    }
                }
            }

            SectionDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Default 3D Camera",
                    color = BayRideColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WorldCameraPreset.entries.forEach { preset ->
                        val isSelected = profile.preferredWorldCamera == preset
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    deps.updateProfile(profile.copy(preferredWorldCamera = preset))
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) BayRideColors.Cyan.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) BayRideColors.Cyan else Color.White.copy(alpha = 0.12f)
                            )
                        ) {
                            Text(
                                text = preset.label,
                                color = if (isSelected) BayRideColors.Cyan else BayRideColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp)
                            )
                        }
                    }
                }
            }

            SectionDivider()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Sky Atmosphere",
                    color = BayRideColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val options: List<Pair<WorldAtmosphere?, String>> = listOf(
                        null to "Auto",
                        WorldAtmosphere.goldenCoast to "Golden",
                        WorldAtmosphere.crispMorning to "Morning",
                        WorldAtmosphere.redwoodMist to "Mist",
                        WorldAtmosphere.sunsetRidge to "Sunset"
                    )
                    options.forEach { (atmo, label) ->
                        val isSelected = profile.preferredAtmosphere == atmo
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    deps.updateProfile(profile.copy(preferredAtmosphere = atmo))
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) BayRideColors.Cyan.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) BayRideColors.Cyan else Color.White.copy(alpha = 0.12f)
                            )
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) BayRideColors.Cyan else BayRideColors.TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp)
                            )
                        }
                    }
                }
            }

            SectionDivider()
            SettingsToggleRow(
                title = "Virtual Pacer Ghost Cyclist",
                checked = profile.showVirtualPacer,
                onCheckedChange = { deps.updateProfile(profile.copy(showVirtualPacer = it)) }
            )

            SectionDivider()
            SettingsToggleRow(
                title = "Show Mini-Map PiP by Default",
                checked = profile.showMiniMapPiP,
                onCheckedChange = { deps.updateProfile(profile.copy(showMiniMapPiP = it)) }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    alertMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { alertMessage = null },
            containerColor = BayRideColors.SheetBg,
            title = {
                Text(
                    text = "BayRide",
                    color = BayRideColors.TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(text = msg, color = BayRideColors.TextSecondary)
            },
            confirmButton = {
                TextButton(onClick = { alertMessage = null }) {
                    Text(text = "OK", color = BayRideColors.Cyan)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SimulatorPresetSummary(preset: SimulatorHardwarePreset) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ProtocolBadge(protocolKind = preset.protocolKind, compact = true)
            if (preset.supportsTilt) {
                SimCapPill("Tilt ${preset.minGradePercent.roundToInt()}/+${preset.maxGradePercent.roundToInt()}%")
            }
            if (preset.supportsRoadFeel) SimCapPill("Road Feel")
            if (preset.supportsDownhillDrive) SimCapPill("Downhill")
            if (preset.supportsLeftRightBalance) SimCapPill("L/R Bal")
            if (preset.supportsVirtualShifting) SimCapPill("Shift")
            if (preset.hasEmbeddedHR) SimCapPill("Embedded HR")
        }
        Text(
            text = preset.description,
            color = BayRideColors.TextSecondary,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun SimCapPill(text: String) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.09f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectedSlotRow(
    slot: SensorSlot,
    info: ConnectedDeviceInfo?,
    slotState: SensorConnectionState,
    profile: RiderProfile,
    bluetooth: BluetoothUiState,
    eco: BleEcosystemUiSnapshot,
    bridgeLabel: String,
    manualResistancePercent: Float,
    onManualResistanceChange: (Float) -> Unit,
    onCommitResistance: (Float) -> Unit,
    onCalibrate: () -> Unit,
    onHeadwindModeChange: (HeadwindControlMode) -> Unit,
    onHeadwindSpeedChange: (Int) -> Unit,
    onDisconnect: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = info?.let { deviceCategoryIcon(it.category) } ?: Icons.Rounded.Sensors,
                contentDescription = null,
                tint = if (slotState.isConnected) BayRideColors.Green else BayRideColors.Orange,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = info?.name ?: slot.displayName,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    info?.protocolUsed?.let { proto ->
                        ProtocolBadge(protocolKind = proto, compact = true)
                    }
                }
                val subParts = listOfNotNull(info?.brand, info?.model).filter { it.isNotBlank() }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (slotState.isConnected) BayRideColors.Green else BayRideColors.Orange)
                    )
                    Text(
                        text = slotState.label,
                        color = if (slotState.isConnected) BayRideColors.Green else BayRideColors.Orange,
                        fontSize = 11.sp
                    )
                    if (subParts.isNotEmpty()) {
                        Text(
                            text = "• ${subParts.joinToString(" ")}",
                            color = BayRideColors.TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            info?.batteryPercent?.let { battery ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = if (battery <= 15) Icons.Rounded.BatteryAlert else Icons.Rounded.BatteryStd,
                        contentDescription = null,
                        tint = if (battery <= 15) BayRideColors.Red else BayRideColors.TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "$battery%",
                        color = if (battery <= 15) BayRideColors.Red else BayRideColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (slotState.isConnected) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                when (slot) {
                    SensorSlot.controllableTrainer -> {
                        SlotMetricText("Pwr", "${bluetooth.powerWatts} W", Color(0xFFFFD54F))
                        SlotMetricText("Cad", "${bluetooth.cadenceRPM.roundToInt()} rpm", BayRideColors.Cyan)
                        SlotMetricText("Spd", profile.formatSpeed(bluetooth.speedKMH / 3.6, includeUnit = true), Color.White)
                        eco.virtualGear?.let { SlotMetricText("Gear", "$it", BayRideColors.Orange) }
                        if (info?.capabilities?.supportsTilt == true) {
                            SlotMetricText(
                                "Tilt",
                                "${eco.activeMinGradePercent.roundToInt()}/+${eco.activeMaxGradePercent.roundToInt()}%",
                                BayRideColors.Green
                            )
                        }
                    }
                    SensorSlot.powerMeter -> {
                        SlotMetricText("Pwr", "${bluetooth.powerWatts} W", Color(0xFFFFD54F))
                        SlotMetricText("Cad", "${bluetooth.cadenceRPM.roundToInt()} rpm", BayRideColors.Cyan)
                        eco.leftRightBalancePercent?.let { bal ->
                            val left = bal.roundToInt().coerceIn(0, 100)
                            SlotMetricText("L/R", "$left/${100 - left}", Color(0xFFFFD54F))
                        }
                    }
                    SensorSlot.cadenceSensor -> {
                        SlotMetricText("Cad", "${bluetooth.cadenceRPM.roundToInt()} rpm", BayRideColors.Cyan)
                    }
                    SensorSlot.speedSensor -> {
                        SlotMetricText("Spd", profile.formatSpeed(bluetooth.speedKMH / 3.6, includeUnit = true), Color(0xFF2DD4BF))
                    }
                    SensorSlot.heartRateMonitor -> {
                        SlotMetricText("HR", bluetooth.heartRateBPM?.let { "$it bpm" } ?: "--", BayRideColors.Pink)
                        eco.hrvRmssdMs?.let { SlotMetricText("HRV", "${it.roundToInt()} ms", BayRideColors.Purple) }
                        eco.hrmContactDetected?.let { ok ->
                            SlotMetricText("Contact", if (ok) "OK" else "Lost", if (ok) BayRideColors.Green else BayRideColors.Orange)
                        }
                    }
                    SensorSlot.accessory -> {
                        eco.coreTempCelsius?.let { SlotMetricText("CORE", String.format(Locale.US, "%.1f°C", it), BayRideColors.Red) }
                        eco.smo2Percent?.let { SlotMetricText("SmO2", "${it.roundToInt()}%", Color(0xFF2EE0B8)) }
                        eco.drivetrainGearLabel?.let { SlotMetricText("Gear", it, Color(0xFFAD73FF)) }
                        if (eco.radarThreatCount > 0) {
                            val radarValue = eco.radarNearestMeters?.let { "${eco.radarThreatCount} (${it}m)" }
                                ?: "${eco.radarThreatCount}"
                            SlotMetricText("Radar", radarValue, Color(0xFFFF5261))
                        }
                        eco.tirePressurePSI?.let { SlotMetricText("TPMS", String.format(Locale.US, "%.1f psi", it), BayRideColors.Orange) }
                        eco.steeringAngleDegrees?.let { SlotMetricText("Steer", String.format(Locale.US, "%+.0f°", it), BayRideColors.Purple) }
                        eco.virtualGear?.let { SlotMetricText("Gear", "$it", BayRideColors.Orange) }
                        if (info?.capabilities?.supportsFanControl == true) {
                            SlotMetricText("Fan", "${eco.fanSpeedPercent}%", Color(0xFF60A5FA))
                        }
                    }
                    SensorSlot.bikeComputer -> {
                        SlotMetricText("Bridge", bridgeLabel, BayRideColors.Cyan)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (slot == SensorSlot.powerMeter ||
                (info?.capabilities?.supportsCalibration == true && slot == SensorSlot.controllableTrainer)
            ) {
                OutlinedButton(
                    onClick = onCalibrate,
                    border = BorderStroke(1.dp, Color(0xFFFFD54F).copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TrackChanges,
                        contentDescription = null,
                        tint = Color(0xFFFFD54F),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Calibrate", color = Color(0xFFFFD54F), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            OutlinedButton(
                onClick = onDisconnect,
                border = BorderStroke(1.dp, BayRideColors.Red.copy(alpha = 0.6f)),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("Disconnect", color = BayRideColors.Red, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Inline resistance slider for non-ERG resistance trainers
        if (slot == SensorSlot.controllableTrainer &&
            info?.capabilities?.let { it.supportsResistanceLevel && !it.supportsERG && !it.supportsSIM } == true
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Resistance Level: ${manualResistancePercent.roundToInt()}%",
                    color = BayRideColors.TextSecondary,
                    fontSize = 11.sp
                )
                Slider(
                    value = manualResistancePercent,
                    onValueChange = onManualResistanceChange,
                    onValueChangeFinished = { onCommitResistance(manualResistancePercent) },
                    valueRange = 0f..100f,
                    steps = 19,
                    colors = SliderDefaults.colors(
                        thumbColor = BayRideColors.Cyan,
                        activeTrackColor = BayRideColors.Cyan,
                        inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                    )
                )
            }
        }

        // Inline Headwind controls for fan-capable accessory
        if (info?.capabilities?.supportsFanControl == true) {
            HeadwindModeRow(selectedMode = profile.headwindMode, onSelectMode = onHeadwindModeChange)
            if (profile.headwindMode == HeadwindControlMode.manual) {
                SettingsSliderRow(
                    title = "Fan Speed",
                    valueLabel = "${eco.fanSpeedPercent}%",
                    value = eco.fanSpeedPercent.toFloat(),
                    range = 0f..100f,
                    steps = 19,
                    accent = Color(0xFF60A5FA),
                    onValueChange = { onHeadwindSpeedChange(it.roundToInt()) }
                )
            }
        }
    }
}

@Composable
private fun HeadwindModeRow(
    selectedMode: HeadwindControlMode,
    onSelectMode: (HeadwindControlMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Headwind Fan Mode",
            color = BayRideColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            HeadwindControlMode.entries.forEach { mode ->
                val isSelected = selectedMode == mode
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .clickable { onSelectMode(mode) },
                    shape = CircleShape,
                    color = if (isSelected) Color(0xFF60A5FA) else Color.White.copy(alpha = 0.08f)
                ) {
                    Text(
                        text = mode.displayName,
                        color = if (isSelected) Color.Black else Color.White.copy(alpha = 0.88f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SlotMetricText(label: String, value: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(text = "$label:", color = BayRideColors.TextSecondary, fontSize = 11.sp)
        Text(text = value, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoveredSensorRow(
    sensor: DiscoveredSensor,
    onPair: (SensorSlot) -> Unit
) {
    val targetSlot = sensor.suggestedSlots.firstOrNull() ?: SensorSlot.controllableTrainer
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onPair(targetSlot) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = deviceCategoryIcon(sensor.category),
            contentDescription = null,
            tint = deviceCategoryColor(sensor.category),
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = sensor.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                sensor.brand?.takeIf { it.isNotBlank() }?.let { brand ->
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(text = brand, color = BayRideColors.TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                sensor.advertisedProtocols.forEach { proto ->
                    ProtocolBadge(protocolKind = proto, compact = true)
                }
                if (sensor.isPassiveBroadcast) {
                    ProtocolBadgeLabel(label = "Broadcast", color = Color(0xFF818CF8), compact = true)
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${sensor.rssi} dBm",
                color = BayRideColors.TextSecondary,
                fontSize = 10.sp
            )
            Text(
                text = "Pair",
                color = BayRideColors.Cyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun SettingsSection(
    header: String,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = header,
            color = BayRideColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = BayRideColors.CardBg,
            border = BorderStroke(1.dp, BayRideColors.HairlineBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
        if (footer != null) {
            Text(
                text = footer,
                color = BayRideColors.TextSecondary,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }
    }
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(
        color = Color.White.copy(alpha = 0.08f),
        thickness = 1.dp
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = BayRideColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = BayRideColors.Cyan
            )
        )
    }
}

@Composable
private fun SettingsSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = BayRideColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueLabel,
                color = accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.16f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent
            )
        )
    }
}

@Composable
private fun SettingsStepperRow(
    title: String,
    valueLabel: String,
    valueColor: Color,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = BayRideColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = valueLabel,
                color = valueColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
            ) {
                IconButton(onClick = onDecrement, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Decrease $title",
                        tint = BayRideColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
            ) {
                IconButton(onClick = onIncrement, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Increase $title",
                        tint = BayRideColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private fun bleAvailabilityLabel(state: BluetoothAvailability): String = when (state) {
    BluetoothAvailability.PoweredOn -> "On"
    BluetoothAvailability.PoweredOff -> "Off — enable Bluetooth in Settings"
    BluetoothAvailability.Unauthorized -> "Permission denied"
    BluetoothAvailability.Unsupported -> "Unsupported (use Simulator mode)"
    BluetoothAvailability.Unknown -> "Checking…"
}
