package com.bayride.app.bluetooth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FtmsProtocolTest {

    @Test
    fun parseIndoorBikeDataWithSpeedPresent() {
        // Flags: Bit 0 = 0 (Instantaneous Speed PRESENT), Bit 2 = 1 (Cadence), Bit 6 = 1 (Power), Bit 9 = 1 (HR)
        val flags = 0x0004 or 0x0040 or 0x0200
        val bytes = byteArrayOf(
            (flags and 0xFF).toByte(),
            ((flags shr 8) and 0xFF).toByte(),
            // Speed: 32.50 km/h => 3250 (0x0CB2)
            0xB2.toByte(), 0x0C,
            // Cadence: 92.5 rpm => 185 (0x00B9)
            0xB9.toByte(), 0x00,
            // Power: 265 W (0x0109)
            0x09, 0x01,
            // Heart Rate: 158 bpm
            158.toByte()
        )

        val parsed = FtmsProtocol.parseIndoorBikeData(bytes)
        assertNotNull(parsed)
        assertEquals(32.50, parsed!!.instantaneousSpeedKMH!!, 0.001)
        assertEquals(92.5, parsed.instantaneousCadenceRPM!!, 0.001)
        assertEquals(265, parsed.instantaneousPowerWatts)
        assertEquals(158, parsed.heartRateBPM)
    }

    @Test
    fun parseIndoorBikeDataWithSpeedAbsentAndOptionalIntermediateFields() {
        // Flags: Bit 0 = 1 (Speed ABSENT), Bit 1 (Avg Speed), Bit 2 (Cadence), Bit 4 (Distance 3B),
        // Bit 5 (Resistance 2B), Bit 6 (Power 2B), Bit 8 (Energy 5B), Bit 9 (HR 1B)
        val flags = 0x0001 or 0x0002 or 0x0004 or 0x0010 or 0x0020 or 0x0040 or 0x0100 or 0x0200
        val bytes = byteArrayOf(
            (flags and 0xFF).toByte(),
            ((flags shr 8) and 0xFF).toByte(),
            // Avg speed: 28.00 km/h => 2800 (0x0AF0)
            0xF0.toByte(), 0x0A,
            // Cadence: 85.0 rpm => 170 (0x00AA)
            0xAA.toByte(), 0x00,
            // Total distance: 12,345 m (0x003039) LE
            0x39, 0x30, 0x00,
            // Resistance: 42
            42, 0x00,
            // Power: 210 W (0x00D2)
            0xD2.toByte(), 0x00,
            // Energy: 5 dummy bytes
            100, 0, 50, 0, 1,
            // Heart Rate: 144 bpm
            144.toByte()
        )

        val parsed = FtmsProtocol.parseIndoorBikeData(bytes)
        assertNotNull(parsed)
        assertNull(parsed!!.instantaneousSpeedKMH)
        assertEquals(28.00, parsed.averageSpeedKMH!!, 0.001)
        assertEquals(85.0, parsed.instantaneousCadenceRPM!!, 0.001)
        assertEquals(12_345, parsed.totalDistanceMeters)
        assertEquals(42, parsed.resistanceLevel)
        assertEquals(210, parsed.instantaneousPowerWatts)
        assertEquals(144, parsed.heartRateBPM)
    }

    @Test
    fun parseIndoorBikeDataAllOptionalFieldsAndHeartRateBounds() {
        // Bit 0=1 (no inst speed), Bit 3 (Avg Cad), Bit 6 (Power neg clamped to 0),
        // Bit 7 (Avg Power), Bit 9 (HR=250 out of range), Bit 10 (MET skip 1B),
        // Bit 11 (Elapsed Time), Bit 12 (Remaining Time)
        val flags = 0x0001 or 0x0008 or 0x0040 or 0x0080 or 0x0200 or 0x0400 or 0x0800 or 0x1000
        val bytes = byteArrayOf(
            (flags and 0xFF).toByte(),
            ((flags shr 8) and 0xFF).toByte(),
            // Avg Cadence: 88.5 rpm => 177 (0x00B1)
            0xB1.toByte(), 0x00,
            // Power: -15 W (0xFFF1) -> clamped to 0
            0xF1.toByte(), 0xFF.toByte(),
            // Avg Power: 220 W (0x00DC)
            0xDC.toByte(), 0x00,
            // HR: 250 (invalid, ignored)
            250.toByte(),
            // MET: 85
            85,
            // Elapsed: 3661 s (0x0E4D)
            0x4D, 0x0E,
            // Remaining: 1200 s (0x04B0)
            0xB0.toByte(), 0x04
        )

        val parsed = FtmsProtocol.parseIndoorBikeData(bytes)
        assertNotNull(parsed)
        assertEquals(88.5, parsed!!.averageCadenceRPM!!, 0.001)
        assertEquals(0, parsed.instantaneousPowerWatts)
        assertEquals(220, parsed.averagePowerWatts)
        assertNull(parsed.heartRateBPM)
        assertEquals(3661, parsed.elapsedTimeSeconds)
        assertEquals(1200, parsed.remainingTimeSeconds)
    }

    @Test
    fun parseIndoorBikeDataTruncatedPacketDoesNotCrash() {
        assertNull(FtmsProtocol.parseIndoorBikeData(byteArrayOf(0x00)))
        val truncated = FtmsProtocol.parseIndoorBikeData(byteArrayOf(0x40, 0x00, 0x10))
        assertNotNull(truncated)
        assertNull(truncated?.instantaneousPowerWatts)
    }

    @Test
    fun controlPointEncoders() {
        assertArrayEquals(byteArrayOf(0x00), FtmsProtocol.requestControl())
        assertArrayEquals(byteArrayOf(0x01), FtmsProtocol.reset())
        assertArrayEquals(byteArrayOf(0x07), FtmsProtocol.startOrResume())
        assertArrayEquals(byteArrayOf(0x08, 0x02), FtmsProtocol.stopOrPause(pause = true))
        assertArrayEquals(byteArrayOf(0x08, 0x01), FtmsProtocol.stopOrPause(pause = false))
        assertArrayEquals(byteArrayOf(0x05, 0xFA.toByte(), 0x00), FtmsProtocol.setTargetPower(watts = 250))
        assertArrayEquals(byteArrayOf(0x05, 0x00, 0x00), FtmsProtocol.setTargetPower(watts = -50))
        assertArrayEquals(byteArrayOf(0x05, 0xC4.toByte(), 0x09), FtmsProtocol.setTargetPower(watts = 5000))

        // Simulation: wind 0, grade +12.5%, crr 0.0040 (40), cw 0.51 (51)
        val sim = FtmsProtocol.setIndoorBikeSimulation(
            windSpeedMPS = 0.0,
            gradePercent = 12.5,
            crr = 0.0040,
            cw = 0.51
        )
        assertEquals(7, sim.size)
        assertEquals(0x11, sim[0].toInt() and 0xFF)
        assertEquals(0, FtmsProtocol.readInt16LE(sim, 1))
        assertEquals(1250, FtmsProtocol.readInt16LE(sim, 3))
        assertEquals(40, sim[5].toInt() and 0xFF)
        assertEquals(51, sim[6].toInt() and 0xFF)

        // Grade clamping: -22% => -1500, +28% => +2000
        val minSim = FtmsProtocol.setIndoorBikeSimulation(gradePercent = -22.0)
        assertEquals(-1500, FtmsProtocol.readInt16LE(minSim, 3))
        val maxSim = FtmsProtocol.setIndoorBikeSimulation(gradePercent = 28.0)
        assertEquals(2000, FtmsProtocol.readInt16LE(maxSim, 3))
    }

    @Test
    fun parseControlResponse() {
        val success = FtmsProtocol.parseControlResponse(byteArrayOf(0x80.toByte(), 0x00, 0x01))
        assertNotNull(success)
        assertEquals(0x00, success!!.requestOpCode)
        assertTrue(success.isSuccess)
        assertEquals("Success", success.resultDescription)

        val err = FtmsProtocol.parseControlResponse(byteArrayOf(0x80.toByte(), 0x11, 0x05))
        assertNotNull(err)
        assertEquals(0x11, err!!.requestOpCode)
        assertFalse(err.isSuccess)
        assertEquals("Control not permitted", err.resultDescription)

        assertNull(FtmsProtocol.parseControlResponse(byteArrayOf(0x81.toByte(), 0x00, 0x01)))
        assertNull(FtmsProtocol.parseControlResponse(byteArrayOf(0x80.toByte(), 0x00)))
    }

    @Test
    fun parseCyclingPowerMeasurement() {
        // CPS: flags Bit 5 = crank data present, power = 300W (0x012C), revs = 10, time = 2048
        val simpleCps = byteArrayOf(0x20, 0x00, 0x2C, 0x01, 0x0A, 0x00, 0x00, 0x08)
        val parsed = FtmsProtocol.parseCyclingPowerMeasurement(simpleCps)
        assertNotNull(parsed)
        assertEquals(300, parsed!!.instantaneousPowerWatts)
        assertEquals(10, parsed.cumulativeCrankRevolutions)
        assertEquals(2048, parsed.lastCrankEventTime)

        // CPS with balance (Bit 0 + Bit 1 right ref, 1B), torque (Bit 2, 2B), wheel rev (Bit 4, 6B), crank rev (Bit 5, 4B)
        val flags = 0x0001 or 0x0002 or 0x0004 or 0x0010 or 0x0020
        val fullCps = byteArrayOf(
            (flags and 0xFF).toByte(),
            ((flags shr 8) and 0xFF).toByte(),
            // Power: 275 W (0x0113)
            0x13, 0x01,
            // Balance: 100 => 50.0%
            100,
            // Torque: 0x0140 = 320 => 10.0 Nm
            0x40, 0x01,
            // Wheel revs: 1, time: 528
            0x01, 0x00, 0x00, 0x00, 0x10, 0x02,
            // Crank revs: 42 (0x002A), Crank time: 3072 (0x0C00)
            0x2A, 0x00, 0x00, 0x0C
        )
        val fullParsed = FtmsProtocol.parseCyclingPowerMeasurement(fullCps)
        assertNotNull(fullParsed)
        assertEquals(275, fullParsed!!.instantaneousPowerWatts)
        assertEquals(50.0, fullParsed.pedalPowerBalancePercent!!, 0.01)
        assertEquals(true, fullParsed.pedalPowerBalanceIsRightReference)
        assertEquals(10.0, fullParsed.accumulatedTorqueNm!!, 0.01)
        assertEquals(1L, fullParsed.cumulativeWheelRevolutions)
        assertEquals(528, fullParsed.lastWheelEventTime)
        assertEquals(42, fullParsed.cumulativeCrankRevolutions)
        assertEquals(3072, fullParsed.lastCrankEventTime)

        // Truncated CPS packets
        assertNull(FtmsProtocol.parseCyclingPowerMeasurement(byteArrayOf(0x00, 0x00, 0x10)))
        val truncatedCrank = FtmsProtocol.parseCyclingPowerMeasurement(byteArrayOf(0x20, 0x00, 0xC8.toByte(), 0x00, 0x01, 0x00))
        assertNotNull(truncatedCrank)
        assertEquals(200, truncatedCrank!!.instantaneousPowerWatts)
        assertNull(truncatedCrank.cumulativeCrankRevolutions)
    }

    @Test
    fun parseFeaturesRangesMachineStatusAndExtendedControlCommands() {
        // Features: cadence(bit1) | power(bit14), targets: powerTarget(bit3) | sim(bit13) | spinDown(bit15)
        val mf = (1L shl 1) or (1L shl 14)
        val ts = (1L shl 3) or (1L shl 13) or (1L shl 15)
        val featBytes = byteArrayOf(
            (mf and 0xFF).toByte(), ((mf shr 8) and 0xFF).toByte(), 0, 0,
            (ts and 0xFF).toByte(), ((ts shr 8) and 0xFF).toByte(), 0, 0
        )
        val feat = FtmsProtocol.parseFitnessMachineFeature(featBytes)!!
        assertTrue(feat.supportsCadence)
        assertTrue(feat.supportsPowerMeasurement)
        assertTrue(feat.supportsPowerTarget)
        assertTrue(feat.supportsIndoorBikeSimulation)
        assertTrue(feat.supportsSpinDown)

        // Inclination range: -15.0% to +20.0%, inc 0.5%
        val incRange = FtmsProtocol.parseSupportedInclinationRange(
            byteArrayOf(0x6A, 0xFF.toByte(), 0xC8.toByte(), 0x00, 0x05, 0x00)
        )!!
        assertEquals(-15.0, incRange.minPercent, 0.01)
        assertEquals(20.0, incRange.maxPercent, 0.01)
        assertEquals(0.5, incRange.incrementPercent, 0.01)

        // Power range: 0..2200 W, inc 1 W
        val pwrRange = FtmsProtocol.parseSupportedPowerRange(
            byteArrayOf(0x00, 0x00, 0x98.toByte(), 0x08, 0x01, 0x00)
        )!!
        assertEquals(0, pwrRange.minWatts)
        assertEquals(2200, pwrRange.maxWatts)
        assertEquals(1, pwrRange.incrementWatts)

        // Machine status
        assertEquals(FtmsMachineStatusEvent.Reset, FtmsProtocol.parseMachineStatus(byteArrayOf(0x01)))
        assertEquals(
            FtmsMachineStatusEvent.TargetPowerChanged(250),
            FtmsProtocol.parseMachineStatus(byteArrayOf(0x08, 0xFA.toByte(), 0x00))
        )

        // Extended control commands
        assertArrayEquals(byteArrayOf(0x04, 125), FtmsProtocol.setTargetResistanceLevel(12.5))
        assertArrayEquals(byteArrayOf(0x13, 0x01), FtmsProtocol.startSpinDown())
        assertArrayEquals(byteArrayOf(0x0C), FtmsProtocol.requestCpsZeroOffsetCalibration())
        val cpsResp = FtmsProtocol.parseCpsControlResponse(byteArrayOf(0x20, 0x0C, 0x01))!!
        assertTrue(cpsResp.isSuccess)
    }

    @Test
    fun uuidsFollowStandardBluetoothBaseFormat() {
        assertEquals("00001826-0000-1000-8000-00805f9b34fb", FtmsUuids.FTMS_SERVICE.toString())
        assertEquals("00002acc-0000-1000-8000-00805f9b34fb", FtmsUuids.FITNESS_MACHINE_FEATURE.toString())
        assertEquals("00002ad2-0000-1000-8000-00805f9b34fb", FtmsUuids.INDOOR_BIKE_DATA.toString())
        assertEquals("00002ad9-0000-1000-8000-00805f9b34fb", FtmsUuids.CONTROL_POINT.toString())
        assertEquals("00002ada-0000-1000-8000-00805f9b34fb", FtmsUuids.MACHINE_STATUS.toString())
        assertEquals("00001818-0000-1000-8000-00805f9b34fb", FtmsUuids.CPS_SERVICE.toString())
        assertEquals("00002a63-0000-1000-8000-00805f9b34fb", FtmsUuids.CYCLING_POWER_MEASUREMENT.toString())
        assertEquals("00002a66-0000-1000-8000-00805f9b34fb", FtmsUuids.CPS_CONTROL_POINT.toString())
        assertEquals("0000180a-0000-1000-8000-00805f9b34fb", FtmsUuids.DEVICE_INFO_SERVICE.toString())
        assertEquals("0000180f-0000-1000-8000-00805f9b34fb", FtmsUuids.BATTERY_SERVICE.toString())
        assertEquals("00002902-0000-1000-8000-00805f9b34fb", FtmsUuids.CCCD.toString())
    }
}
