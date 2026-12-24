package com.bayride.app.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HrmProtocolTest {

    @Test
    fun parse8BitAnd16BitMeasurements() {
        assertEquals(152, HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x00, 152.toByte())))
        assertEquals(162, HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x01, 0xA2.toByte(), 0x00)))
        // With extra flags (sensor contact + energy expended + RR interval)
        assertEquals(
            148,
            HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x1E, 148.toByte(), 0x10, 0x00, 0x80.toByte(), 0x03))
        )
    }

    @Test
    fun parseDetailedMeasurementWithContactEnergyAndRrIntervals() {
        // flags = contact supported(0x04) | detected(0x02) | energy(0x08) | RR(0x10) = 0x1E
        // HR = 148, energy = 256 kJ (0x0100), RR1 = 1024 (1000 ms), RR2 = 972 (~949.2 ms)
        val payload = byteArrayOf(0x1E, 148.toByte(), 0x00, 0x01, 0x00, 0x04, 0xCC.toByte(), 0x03)
        val parsed = HrmProtocol.parseDetailedMeasurement(payload)
        assertNotNull(parsed)
        assertEquals(148, parsed!!.bpm)
        assertTrue(parsed.sensorContactSupported)
        assertTrue(parsed.sensorContactDetected)
        assertEquals(256, parsed.energyExpendedKJ)
        assertEquals(2, parsed.rrIntervalsMS.size)
        assertEquals(1000.0, parsed.rrIntervalsMS[0], 0.1)
        assertEquals(949.2, parsed.rrIntervalsMS[1], 0.5)

        val rmssd = HrmProtocol.computeRmssd(parsed.rrIntervalsMS)
        assertNotNull(rmssd)
        assertEquals(50.8, rmssd!!, 0.5)
    }

    @Test
    fun parseBodySensorLocationAndRmssdBounds() {
        assertEquals(HrBodySensorLocation.CHEST, HrmProtocol.parseBodySensorLocation(byteArrayOf(0x01)))
        assertEquals(HrBodySensorLocation.WRIST, HrmProtocol.parseBodySensorLocation(byteArrayOf(0x02)))
        assertNull(HrmProtocol.parseBodySensorLocation(byteArrayOf(0x7F)))

        assertNull(HrmProtocol.computeRmssd(listOf(800.0)))
        assertNull(HrmProtocol.computeRmssd(listOf(200.0, 2500.0))) // out of physiological range
        assertEquals(40.0, HrmProtocol.computeRmssd(listOf(800.0, 840.0, 800.0))!!, 0.01)
    }

    @Test
    fun parseHeartRateBounds() {
        assertNull(HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x00, 0)))
        assertEquals(1, HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x00, 1)))
        assertEquals(249, HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x00, 249.toByte())))
        assertNull(HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x00, 250.toByte())))
        assertNull(HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x01, 0x2C, 0x01))) // 300 bpm
    }

    @Test
    fun parseTruncatedPayloadsReturnNull() {
        assertNull(HrmProtocol.parseHeartRateMeasurement(byteArrayOf()))
        assertNull(HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x00)))
        assertNull(HrmProtocol.parseHeartRateMeasurement(byteArrayOf(0x01, 0xA2.toByte())))
    }

    @Test
    fun hrmUuidsFollowStandardBluetoothBaseFormat() {
        assertEquals("0000180d-0000-1000-8000-00805f9b34fb", HrmUuids.HEART_RATE_SERVICE.toString())
        assertEquals("00002a37-0000-1000-8000-00805f9b34fb", HrmUuids.HEART_RATE_MEASUREMENT.toString())
        assertEquals("00002a38-0000-1000-8000-00805f9b34fb", HrmUuids.BODY_SENSOR_LOCATION.toString())
        assertEquals("00002a39-0000-1000-8000-00805f9b34fb", HrmUuids.HEART_RATE_CONTROL_POINT.toString())
    }
}
