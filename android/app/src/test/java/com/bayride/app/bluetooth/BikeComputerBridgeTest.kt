package com.bayride.app.bluetooth

import com.bayride.app.bluetooth.protocols.CscProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BikeComputerBridgeTest {

    @Test
    fun cyclingPowerPacketRoundTripWithBalanceAndCrank() {
        val packet = BikeComputerBridge.encodeCyclingPowerPacket(
            watts = 312,
            leftRightBalancePercent = 48.5,
            crankRevolutions = 1234,
            crankEventTime1024 = 45_678
        )
        val parsed = FtmsProtocol.parseCyclingPowerMeasurement(packet)
        assertNotNull(parsed)
        assertEquals(312, parsed!!.instantaneousPowerWatts)
        assertEquals(48.5, parsed.pedalPowerBalancePercent!!, 0.01)
        assertEquals(1234, parsed.cumulativeCrankRevolutions)
        assertEquals(45_678, parsed.lastCrankEventTime)
    }

    @Test
    fun cyclingPowerPacketPowerOnlyAndNegativeClamp() {
        val packet = BikeComputerBridge.encodeCyclingPowerPacket(watts = 205)
        assertEquals(4, packet.size)
        val parsed = FtmsProtocol.parseCyclingPowerMeasurement(packet)!!
        assertEquals(205, parsed.instantaneousPowerWatts)
        assertNull(parsed.pedalPowerBalancePercent)
        assertNull(parsed.cumulativeCrankRevolutions)

        val clamped = BikeComputerBridge.encodeCyclingPowerPacket(watts = -50)
        assertEquals(0, FtmsProtocol.parseCyclingPowerMeasurement(clamped)!!.instantaneousPowerWatts)
    }

    @Test
    fun cscPacketRoundTripModes() {
        val both = BikeComputerBridge.encodeCscPacket(
            wheelRevolutions = 98_765L,
            wheelEventTime1024 = 2048,
            crankRevolutions = 4321,
            crankEventTime1024 = 1024
        )
        assertEquals(11, both.size)
        val pBoth = CscProtocol.parseMeasurement(both)!!
        assertTrue(pBoth.hasWheelData)
        assertEquals(98_765L, pBoth.cumulativeWheelRevolutions)
        assertEquals(2048, pBoth.lastWheelEventTime)
        assertTrue(pBoth.hasCrankData)
        assertEquals(4321, pBoth.cumulativeCrankRevolutions)
        assertEquals(1024, pBoth.lastCrankEventTime)

        val wheelOnly = BikeComputerBridge.encodeCscPacket(500L, 10_000, null, null)
        assertEquals(7, wheelOnly.size)
        val pWheel = CscProtocol.parseMeasurement(wheelOnly)!!
        assertTrue(pWheel.hasWheelData)
        assertFalse(pWheel.hasCrankData)

        val crankOnly = BikeComputerBridge.encodeCscPacket(null, null, 88, 3000)
        assertEquals(5, crankOnly.size)
        val pCrank = CscProtocol.parseMeasurement(crankOnly)!!
        assertFalse(pCrank.hasWheelData)
        assertTrue(pCrank.hasCrankData)
    }

    @Test
    fun heartRatePacketRoundTrip() {
        val packet = BikeComputerBridge.encodeHeartRatePacket(bpm = 162)
        assertEquals(2, packet.size)
        assertEquals(162, HrmProtocol.parseHeartRateMeasurement(packet))

        val low = BikeComputerBridge.encodeHeartRatePacket(bpm = 54)
        assertEquals(54, HrmProtocol.parseHeartRateMeasurement(low))
    }
}
