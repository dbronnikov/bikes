package com.bayride.app.bluetooth

import com.bayride.app.bluetooth.protocols.AntFecFrame
import com.bayride.app.bluetooth.protocols.AntFecProtocol
import com.bayride.app.bluetooth.protocols.BleStandardHelpers
import com.bayride.app.bluetooth.protocols.Concept2Pm5Protocol
import com.bayride.app.bluetooth.protocols.CoreTempProtocol
import com.bayride.app.bluetooth.protocols.CscKinematicsTracker
import com.bayride.app.bluetooth.protocols.CscProtocol
import com.bayride.app.bluetooth.protocols.CyclingRadarProtocol
import com.bayride.app.bluetooth.protocols.EchelonProtocol
import com.bayride.app.bluetooth.protocols.ElectronicShiftingProtocol
import com.bayride.app.bluetooth.protocols.KeiserM3iProtocol
import com.bayride.app.bluetooth.protocols.MuscleOxygenProtocol
import com.bayride.app.bluetooth.protocols.RadarThreatLevel
import com.bayride.app.bluetooth.protocols.SterzoProtocol
import com.bayride.app.bluetooth.protocols.TirePressureProtocol
import com.bayride.app.bluetooth.protocols.VirtualPowerLibrary
import com.bayride.app.bluetooth.protocols.WahooHeadwindProtocol
import com.bayride.app.bluetooth.protocols.WahooLegacyProtocol
import com.bayride.app.bluetooth.protocols.ZwiftControllerEvent
import com.bayride.app.bluetooth.protocols.ZwiftControllerProtocol
import com.bayride.app.model.TacxRoadSurfacePattern
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtendedProtocolsTest {

    // MARK: - ANT+ FE-C

    @Test
    fun antFecEncodeAndParseRoundTrips() {
        val targetFrame = AntFecProtocol.encodeTargetPower(250)
        assertEquals(13, targetFrame.size)
        assertEquals(0xA4, targetFrame[0].toInt() and 0xFF)
        assertEquals(0x31, targetFrame[4].toInt() and 0xFF)
        assertEquals(1000, FtmsProtocol.readUInt16LE(targetFrame, 10))

        val trackFrame = AntFecProtocol.encodeTrackResistance(gradePercent = 8.5, crr = 0.004)
        assertEquals(0x33, trackFrame[4].toInt() and 0xFF)
        assertEquals(20_850, FtmsProtocol.readUInt16LE(trackFrame, 9))
        assertEquals(80, trackFrame[11].toInt() and 0xFF)

        val roadFeelFrame = AntFecProtocol.encodeTacxRoadSurface(
            patternCode = TacxRoadSurfacePattern.cobblestonesHard.code,
            intensityPercent = 100
        )
        val parsedRoadFeel = AntFecProtocol.parseFrame(roadFeelFrame)
        assertTrue(parsedRoadFeel is AntFecFrame.TacxRoadSurface)
        val rf = (parsedRoadFeel as AntFecFrame.TacxRoadSurface).data
        assertEquals(TacxRoadSurfacePattern.cobblestonesHard.code, rf.patternRaw)
        assertEquals(255, rf.intensity)

        // Page 25 Stationary Bike Data
        val page25 = AntFecProtocol.encodeFrame(
            byteArrayOf(0x19, 0x05, 88, 0x00, 0x01, 0x2C, 0x01, 0x00)
        )
        val parsed25 = AntFecProtocol.parseFrame(page25) as AntFecFrame.StationaryBikeData
        assertEquals(5, parsed25.data.updateEventCount)
        assertEquals(88.0, parsed25.data.instantaneousCadenceRPM!!, 0.01)
        assertEquals(300, parsed25.data.instantaneousPowerWatts)

        // Page 16 General Data
        val page16 = AntFecProtocol.encodeFrame(
            byteArrayOf(0x10, 0x19, 40, 100, 0xE8.toByte(), 0x03, 150.toByte(), 0x30)
        )
        val parsed16 = AntFecProtocol.parseFrame(page16) as AntFecFrame.GeneralData
        assertEquals(10.0, parsed16.data.elapsedTimeSeconds, 0.01)
        assertEquals(100, parsed16.data.distanceMeters)
        assertEquals(3.6, parsed16.data.speedKMH!!, 0.01)
        assertEquals(150, parsed16.data.heartRateBPM)

        // Page 17 General Settings
        val page17 = AntFecProtocol.encodeFrame(
            byteArrayOf(0x11, 0xFF.toByte(), 0xFF.toByte(), 210.toByte(), 0xF4.toByte(), 0x01, 100, 0x00)
        )
        val parsed17 = AntFecProtocol.parseFrame(page17) as AntFecFrame.GeneralSettings
        assertEquals(2.10, parsed17.data.cycleLengthMeters!!, 0.001)
        assertEquals(5.0, parsed17.data.inclinePercent!!, 0.01)
        assertEquals(50.0, parsed17.data.resistanceLevelPercent!!, 0.01)

        // Page 80 Manufacturer Info (Garmin Tacx NEO 2T)
        val page80 = AntFecProtocol.encodeFrame(
            byteArrayOf(0x50, 0xFF.toByte(), 0xFF.toByte(), 1, 89, 0, 0x3B, 0x0B)
        )
        val parsed80 = AntFecProtocol.parseFrame(page80) as AntFecFrame.ManufacturerInfo
        assertEquals(89, parsed80.data.manufacturerID)
        assertEquals(2875, parsed80.data.modelNumber)

        // Page 81 Product Info
        val page81 = AntFecProtocol.encodeFrame(
            byteArrayOf(0x51, 0xFF.toByte(), 12, 4, 0x01, 0x00, 0x00, 0x00)
        )
        val parsed81 = AntFecProtocol.parseFrame(page81) as AntFecFrame.ProductInfo
        assertEquals("4.12", parsed81.data.swRevision)
        assertEquals(1L, parsed81.data.serialNumber)

        // Bad checksum rejected
        val bad = targetFrame.clone()
        bad[12] = (bad[12].toInt() xor 0xFF).toByte()
        assertNull(AntFecProtocol.parseFrame(bad))
    }

    @Test
    fun antFecAdditionalEncoders() {
        val basic = AntFecProtocol.encodeBasicResistance(50.0)
        assertEquals(0x30, basic[4].toInt() and 0xFF)
        assertEquals(100, basic[11].toInt() and 0xFF)

        val wind = AntFecProtocol.encodeWindResistance(0.51, 0.0, 1.0)
        assertEquals(0x32, wind[4].toInt() and 0xFF)
        assertEquals(51, wind[9].toInt() and 0xFF)
        assertEquals(127, wind[10].toInt() and 0xFF)
        assertEquals(100, wind[11].toInt() and 0xFF)

        val user = AntFecProtocol.encodeUserConfiguration(75.0, 8.5, 0.70)
        assertEquals(0x37, user[4].toInt() and 0xFF)
        assertEquals(7500, FtmsProtocol.readUInt16LE(user, 5))

        val req = AntFecProtocol.encodeRequestDataPage(0x50)
        assertEquals(0x46, req[4].toInt() and 0xFF)
        assertEquals(0x50, req[10].toInt() and 0xFF)
    }

    // MARK: - CSC & Virtual Power

    @Test
    fun cscMeasurementAndKinematicsTrackerWithWraparound() {
        val pkt = byteArrayOf(0x03, 0x0A, 0x00, 0x00, 0x00, 0x00, 0x00, 0x05, 0x00, 0x00, 0x00)
        val m1 = CscProtocol.parseMeasurement(pkt)!!
        assertTrue(m1.hasWheelData)
        assertTrue(m1.hasCrankData)

        val tracker = CscKinematicsTracker(wheelCircumferenceMM = 2000, idleTimeoutSeconds = 4.0)
        val r1 = tracker.update(m1, timestampMillis = 0L)
        assertNull(r1.speedKMH)
        assertNull(r1.cadenceRPM)

        // +4 wheel revs in 1024 ticks (1.0s) => 8m/s => 28.8 km/h; +2 crank revs in 1024 ticks => 120 rpm
        val pkt2 = byteArrayOf(0x03, 0x0E, 0x00, 0x00, 0x00, 0x00, 0x04, 0x07, 0x00, 0x00, 0x04)
        val r2 = tracker.update(CscProtocol.parseMeasurement(pkt2)!!, timestampMillis = 1000L)
        assertEquals(28.8, r2.speedKMH!!, 0.01)
        assertEquals(120.0, r2.cadenceRPM!!, 0.01)

        // Idle timeout resets to 0
        val rIdle = tracker.update(CscProtocol.parseMeasurement(pkt2)!!, timestampMillis = 6000L)
        assertEquals(0.0, rIdle.speedKMH!!, 0.001)
        assertEquals(0.0, rIdle.cadenceRPM!!, 0.001)
    }

    @Test
    fun virtualPowerLibraryHas12Curves() {
        assertEquals(12, VirtualPowerLibrary.allCurves.size)
        for (curve in VirtualPowerLibrary.allCurves) {
            val w = curve.watts(30.0)
            assertTrue("Expected positive watts for ${curve.id}", w in 150..280)
            assertEquals(0, curve.watts(0.0))
        }
        assertEquals(
            VirtualPowerLibrary.watts(25.0, "generic_fluid"),
            VirtualPowerLibrary.watts(25.0, "unknown_curve_id")
        )
    }

    // MARK: - Wahoo Legacy & Headwind

    @Test
    fun wahooLegacyAndHeadwindProtocols() {
        assertArrayEquals(byteArrayOf(0x20, 0xEE.toByte(), 0xFC.toByte()), WahooLegacyProtocol.unlock())
        assertArrayEquals(byteArrayOf(0x42, 0xFA.toByte(), 0x00), WahooLegacyProtocol.setErgMode(250))
        assertEquals(7, WahooLegacyProtocol.setSimMode(80.0, 0.004, 0.51).size)
        assertEquals(3, WahooLegacyProtocol.setGrade(0.0).size)
        assertEquals(3, WahooLegacyProtocol.setResistance(50.0).size)
        assertEquals(3, WahooLegacyProtocol.setWheelCircumference(2105).size)
        assertTrue(WahooLegacyProtocol.parseResponse(byteArrayOf(0x01, 0x42))!!.isSuccess)

        assertArrayEquals(byteArrayOf(0x02, 0x00), WahooHeadwindProtocol.setOff())
        assertArrayEquals(byteArrayOf(0x02, 75), WahooHeadwindProtocol.setManualSpeed(75))
        assertArrayEquals(byteArrayOf(0x04, 0x02), WahooHeadwindProtocol.setHeartRateMode())
        assertArrayEquals(byteArrayOf(0x04, 0x03), WahooHeadwindProtocol.setSpeedMode())

        val st = WahooHeadwindProtocol.parseState(byteArrayOf(0xFD.toByte(), 0x01, 60, 0x02))!!
        assertEquals(60, st.speedPercent)
        assertEquals(0x02, st.modeCode)

        assertEquals(0, WahooHeadwindProtocol.recommendedFanPercent(140, 200, 30.0, "off"))
        assertEquals(50, WahooHeadwindProtocol.recommendedFanPercent(140, 200, 30.0, "manual"))
        assertEquals(50, WahooHeadwindProtocol.recommendedFanPercent(140, 200, 30.0, "heartRate"))
        assertEquals(100, WahooHeadwindProtocol.recommendedFanPercent(140, 200, 45.0, "speed"))
    }

    // MARK: - Concept2 PM5, Keiser M3i, Sterzo, Zwift Controller, CORE Temp

    @Test
    fun concept2KeiserSterzoZwiftCoreParsers() {
        val c2Gen = Concept2Pm5Protocol.parseGeneralStatus(byteArrayOf(0xE8.toByte(), 0x03, 0x00, 0xC4.toByte(), 0x09, 0x00))!!
        assertEquals(10.0, c2Gen.elapsedTimeSeconds, 0.01)
        assertEquals(250.0, c2Gen.distanceMeters, 0.01)

        // Pace = 100.00s / 500m (10000 = 0x2710) => speed = 5 m/s => P = 2.80 * 125 = 350 W
        val c2Add = Concept2Pm5Protocol.parseAdditionalStatus(
            byteArrayOf(0, 0, 0, 0x88.toByte(), 0x13, 90, 155.toByte(), 0x10, 0x27)
        )!!
        assertEquals(350, c2Add.powerWatts)
        assertEquals(90.0, c2Add.cadenceRPM, 0.01)
        assertEquals(155, c2Add.heartRateBPM)

        // Keiser M3i with company ID prefix 0x02, 0x01
        val keiser = KeiserM3iProtocol.parseManufacturerData(
            byteArrayOf(0x02, 0x01, 6, 30, 0, 0, 0x84.toByte(), 0x03, 0xDC.toByte(), 0x05, 0xDC.toByte(), 0x00, 0x32, 0x00)
        )!!
        assertEquals(90.0, keiser.cadenceRPM, 0.1)
        assertEquals(150, keiser.heartRateBPM)
        assertEquals(220, keiser.powerWatts)

        // Sterzo 15.0 deg float32 LE
        val bits = (15.0f).toRawBits()
        val sterzoBytes = byteArrayOf(
            (bits and 0xFF).toByte(),
            ((bits ushr 8) and 0xFF).toByte(),
            ((bits ushr 16) and 0xFF).toByte(),
            ((bits ushr 24) and 0xFF).toByte()
        )
        assertEquals(15.0, SterzoProtocol.parseSteeringAngle(sterzoBytes)!!, 0.001)
        assertArrayEquals(byteArrayOf(0x03, 0x10), SterzoProtocol.activationChallengeResponse())

        // Zwift Controller
        assertEquals("RideOn", ZwiftControllerProtocol.handshake().toString(Charsets.UTF_8))
        assertEquals(ZwiftControllerEvent.ShiftUp, ZwiftControllerProtocol.parseEvent(byteArrayOf(0x23, 0x01)))
        assertEquals(ZwiftControllerEvent.ShiftDown, ZwiftControllerProtocol.parseEvent(byteArrayOf(0x23, 0x02)))
        assertEquals(ZwiftControllerEvent.SteerLeft, ZwiftControllerProtocol.parseEvent(byteArrayOf(0x03)))
        assertEquals(ZwiftControllerEvent.SteerRight, ZwiftControllerProtocol.parseEvent(byteArrayOf(0x04)))

        // CORE Body Temp: 37.5 C = mantissa 375 (0x000177), exponent -1 (0xFF)
        val tempC = CoreTempProtocol.parseTemperatureCelsius(byteArrayOf(0x00, 0x77, 0x01, 0x00, 0xFF.toByte()))!!
        assertEquals(37.5, tempC, 0.01)
        // NaN rejected
        assertNull(CoreTempProtocol.parseTemperatureCelsius(byteArrayOf(0x00, 0xFF.toByte(), 0xFF.toByte(), 0x7F, 0x00)))

        // Standard BLE helpers
        assertEquals(85, BleStandardHelpers.parseBatteryLevel(byteArrayOf(85)))
        assertNull(BleStandardHelpers.parseBatteryLevel(byteArrayOf(101)))
        assertEquals("Wahoo", BleStandardHelpers.parseUtf8String(byteArrayOf('W'.code.toByte(), 'a'.code.toByte(), 'h'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte(), 0)))
    }

    // MARK: - Extended Accessories (Echelon, Shifting, Radar, SmO2, TPMS)

    @Test
    fun echelonShiftingRadarSmo2AndTpmsParsers() {
        assertEquals(2, EchelonProtocol.handshakePackets().size)
        val echRes = EchelonProtocol.parseSensorPacket(byteArrayOf(0xF0.toByte(), 0xD2.toByte(), 0x01, 16, 0x00))!!
        assertEquals(16, echRes.resistanceLevel)
        val echData = EchelonProtocol.parseSensorPacket(
            byteArrayOf(0xF0.toByte(), 0xD1.toByte(), 0, 0, 0, 0, 0, 0, 0, 0x00, 80, 12)
        )!!
        assertEquals(80.0, echData.cadenceRPM, 0.01)
        assertEquals(12, echData.resistanceLevel)
        assertTrue(echData.estimatedPowerWatts > 0)
        assertEquals(0, EchelonProtocol.estimatePowerWatts(12, 0.0))

        val di2 = ElectronicShiftingProtocol.parseShimanoDi2(byteArrayOf(2, 7, 80))!!
        assertEquals("2-7", di2.gearLabel)
        assertEquals(80, di2.batteryPercent)
        assertNull(ElectronicShiftingProtocol.parseShimanoDi2(byteArrayOf(4, 7)))

        // Radar: 1-byte header + 2 targets
        val radar = CyclingRadarProtocol.parsePacket(
            byteArrayOf(0x00, (0x80 or 0x01).toByte(), 35, 65, (0x40 or 0x02).toByte(), 90, 40)
        )!!
        assertEquals(2, radar.targets.size)
        assertEquals(RadarThreatLevel.FAST_APPROACHING, radar.highestThreat)
        assertEquals(35, radar.nearestMeters)

        // Moxy SmO2: 68.5% (685 = 0x02AD), tHb 12.34 g/dL (1234 = 0x04D2)
        val moxy = MuscleOxygenProtocol.parseMoxyPacket(byteArrayOf(0xAD.toByte(), 0x02, 0xD2.toByte(), 0x04))!!
        assertEquals(68.5, moxy.smo2Percent, 0.01)
        assertEquals(12.34, moxy.totalHemoglobinGDl!!, 0.01)
        assertNull(MuscleOxygenProtocol.parseMoxyPacket(byteArrayOf(0xFF.toByte(), 0xFF.toByte())))

        // Tire Pressure: 72.5 PSI (725 = 0x02D5), front (1)
        val tpms = TirePressureProtocol.parsePacket(byteArrayOf(0xD5.toByte(), 0x02, 0x01))!!
        assertEquals(72.5, tpms.psi, 0.01)
        assertEquals(true, tpms.isFront)
        assertEquals(72.5 * 0.0689476, tpms.bar, 0.001)
    }
}
