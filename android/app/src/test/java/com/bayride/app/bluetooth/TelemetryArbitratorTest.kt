package com.bayride.app.bluetooth

import com.bayride.app.bluetooth.protocols.VirtualPowerLibrary
import com.bayride.app.model.ConnectedDeviceInfo
import com.bayride.app.model.DeviceCapabilities
import com.bayride.app.model.DeviceCategory
import com.bayride.app.model.DeviceProtocolKind
import com.bayride.app.model.SensorSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class TelemetryArbitratorTest {

    @Test
    fun powerMatchPrefersPowerMeterWhenEnabled() {
        val out = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(
                trainerPowerWatts = 220,
                trainerProtocol = DeviceProtocolKind.ftms,
                trainerName = "KICKR CORE",
                powerMeterWatts = 238,
                powerMeterName = "Assioma DUO",
                preferPowerMeterSource = true
            )
        )
        assertEquals(238, out.powerWatts)
        assertEquals("Assioma DUO", out.powerSourceLabel)
        assertEquals(DeviceProtocolKind.cps, out.activeProtocolKind)
        assertFalse(out.isUsingVirtualPower)
    }

    @Test
    fun powerMatchPrefersTrainerWhenDisabled() {
        val out = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(
                trainerPowerWatts = 220,
                trainerProtocol = DeviceProtocolKind.ftms,
                trainerName = "KICKR CORE",
                powerMeterWatts = 238,
                powerMeterName = "Assioma DUO",
                preferPowerMeterSource = false
            )
        )
        assertEquals(220, out.powerWatts)
        assertEquals("KICKR CORE", out.powerSourceLabel)
        assertEquals(DeviceProtocolKind.ftms, out.activeProtocolKind)
        assertFalse(out.isUsingVirtualPower)
    }

    @Test
    fun fallbackFromPowerMeterToTrainerWhenPmNull() {
        val out = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(
                trainerPowerWatts = 195,
                trainerProtocol = DeviceProtocolKind.antFEC,
                trainerName = "Tacx NEO 2T",
                powerMeterWatts = null,
                preferPowerMeterSource = true
            )
        )
        assertEquals(195, out.powerWatts)
        assertEquals("Tacx NEO 2T", out.powerSourceLabel)
        assertEquals(DeviceProtocolKind.antFEC, out.activeProtocolKind)
        assertFalse(out.isUsingVirtualPower)
    }

    @Test
    fun fallbackToVirtualPowerFromCscSpeed() {
        val speedKMH = 30.0
        val expected = VirtualPowerLibrary.watts(speedKMH, "kurt_kinetic_road_machine")
        val out = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(
                cscSpeedKMH = speedKMH,
                cscSensorName = "Wahoo RPM Speed",
                preferPowerMeterSource = true,
                classicTrainerCurveId = "kurt_kinetic_road_machine"
            )
        )
        assertEquals(expected, out.powerWatts)
        assertEquals("Virtual Power", out.powerSourceLabel)
        assertEquals(DeviceProtocolKind.csc, out.activeProtocolKind)
        assertTrue(out.isUsingVirtualPower)
    }

    @Test
    fun noPowerSourcesReturnsZeroAndNone() {
        val out = TelemetryArbitrator.arbitrate(TelemetrySourceInput())
        assertEquals(0, out.powerWatts)
        assertEquals(0.0, out.cadenceRPM, 0.001)
        assertEquals(0.0, out.speedKMH, 0.001)
        assertNull(out.heartRateBPM)
        assertEquals("None", out.powerSourceLabel)
        assertNull(out.activeProtocolKind)
        assertFalse(out.isUsingVirtualPower)
    }

    @Test
    fun cadenceSpeedAndHeartRatePriority() {
        val all = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(
                trainerCadenceRPM = 80.0,
                powerMeterCadenceRPM = 85.0,
                cscCadenceRPM = 92.0,
                trainerSpeedKMH = 28.5,
                cscSpeedKMH = 31.2,
                trainerHeartRateBPM = 148,
                hrmBPM = 155
            )
        )
        assertEquals(92.0, all.cadenceRPM, 0.001)
        assertEquals(31.2, all.speedKMH, 0.001)
        assertEquals(155, all.heartRateBPM)

        val fallback = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(
                trainerCadenceRPM = 80.0,
                powerMeterCadenceRPM = 85.0,
                trainerSpeedKMH = 28.5,
                trainerHeartRateBPM = 148
            )
        )
        assertEquals(85.0, fallback.cadenceRPM, 0.001)
        assertEquals(28.5, fallback.speedKMH, 0.001)
        assertEquals(148, fallback.heartRateBPM)
    }

    @Test
    fun extendedMetricsPassthroughAndBalancePriority() {
        val out = TelemetryArbitrator.arbitrate(
            TelemetrySourceInput(
                trainerLeftRightBalance = 48.8,
                powerMeterLeftRightBalance = 51.2,
                hrmRmssdMs = 34.2,
                hrmContactDetected = true,
                coreTempCelsius = 38.4,
                steeringAngleDegrees = -12.5,
                virtualGear = 16,
                smo2Percent = 68.5,
                radarThreatCount = 2,
                radarNearestMeters = 42,
                drivetrainGearLabel = "2-7",
                tirePressurePSI = 72.4
            )
        )
        assertEquals(51.2, out.leftRightBalancePercent!!, 0.001)
        assertEquals(34.2, out.hrvRmssdMs!!, 0.001)
        assertEquals(true, out.hrmContactDetected)
        assertEquals(38.4, out.coreTempCelsius!!, 0.001)
        assertEquals(-12.5, out.steeringAngleDegrees!!, 0.001)
        assertEquals(16, out.virtualGear)
        assertEquals(68.5, out.smo2Percent!!, 0.001)
        assertEquals(2, out.radarThreatCount)
        assertEquals(42, out.radarNearestMeters)
        assertEquals("2-7", out.drivetrainGearLabel)
        assertEquals(72.4, out.tirePressurePSI!!, 0.001)
    }

    @Test
    fun buildRecordedMetadataOrderingAndDeduplication() {
        val sharedCscId = UUID.randomUUID().toString()
        val connected = mapOf(
            SensorSlot.accessory to makeInfo(name = "Headwind", category = DeviceCategory.accessory, slot = SensorSlot.accessory, proto = DeviceProtocolKind.headwind),
            SensorSlot.bikeComputer to makeInfo(name = "Edge 1050", category = DeviceCategory.bikeComputer, slot = SensorSlot.bikeComputer, proto = DeviceProtocolKind.bleBridgePeripheral),
            SensorSlot.heartRateMonitor to makeInfo(name = "Polar H10", category = DeviceCategory.heartRateMonitor, slot = SensorSlot.heartRateMonitor, proto = DeviceProtocolKind.hrm),
            SensorSlot.cadenceSensor to makeInfo(id = sharedCscId, name = "CSC Combo", category = DeviceCategory.speedCadence, slot = SensorSlot.cadenceSensor, proto = DeviceProtocolKind.csc),
            SensorSlot.speedSensor to makeInfo(id = sharedCscId, name = "CSC Combo", category = DeviceCategory.speedCadence, slot = SensorSlot.speedSensor, proto = DeviceProtocolKind.csc),
            SensorSlot.powerMeter to makeInfo(name = "Assioma DUO", category = DeviceCategory.powerMeter, slot = SensorSlot.powerMeter, proto = DeviceProtocolKind.cps),
            SensorSlot.controllableTrainer to makeInfo(name = "KICKR BIKE PRO", category = DeviceCategory.smartBike, slot = SensorSlot.controllableTrainer, proto = DeviceProtocolKind.ftms)
        )

        val names = TelemetryArbitrator.buildRecordedMetadata(connected).map { it.name }
        assertEquals(
            listOf("KICKR BIKE PRO", "Assioma DUO", "CSC Combo", "Polar H10", "Edge 1050", "Headwind"),
            names
        )
    }

    @Test
    fun selectPrimaryDeviceRespectsPowerMeterPreference() {
        val trainer = makeInfo(name = "Tacx NEO 2T", category = DeviceCategory.smartTrainer, slot = SensorSlot.controllableTrainer, proto = DeviceProtocolKind.ftms)
        val pm = makeInfo(name = "Assioma DUO", category = DeviceCategory.powerMeter, slot = SensorSlot.powerMeter, proto = DeviceProtocolKind.cps)
        val hrm = makeInfo(name = "Polar H10", category = DeviceCategory.heartRateMonitor, slot = SensorSlot.heartRateMonitor, proto = DeviceProtocolKind.hrm)

        val connected = mapOf(
            SensorSlot.controllableTrainer to trainer,
            SensorSlot.powerMeter to pm,
            SensorSlot.heartRateMonitor to hrm
        )
        assertEquals("Assioma DUO", TelemetryArbitrator.selectPrimaryDevice(connected, preferPowerMeter = true)?.name)
        assertEquals("Tacx NEO 2T", TelemetryArbitrator.selectPrimaryDevice(connected, preferPowerMeter = false)?.name)
        assertEquals("Polar H10", TelemetryArbitrator.selectPrimaryDevice(mapOf(SensorSlot.heartRateMonitor to hrm), true)?.name)
        assertNull(TelemetryArbitrator.selectPrimaryDevice(emptyMap(), true))
    }

    private fun makeInfo(
        id: String = UUID.randomUUID().toString(),
        name: String,
        category: DeviceCategory,
        slot: SensorSlot,
        proto: DeviceProtocolKind
    ) = ConnectedDeviceInfo(
        id = id,
        name = name,
        category = category,
        slot = slot,
        protocolUsed = proto,
        brand = "TestBrand",
        model = name,
        firmwareVersion = "1.0",
        batteryPercent = 90,
        rssi = -60,
        capabilities = DeviceCapabilities(),
        fitManufacturerID = 255
    )
}
