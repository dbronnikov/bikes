package com.bayride.app.integrations

import com.bayride.app.model.DeviceCategory
import com.bayride.app.model.DeviceProtocolKind
import com.bayride.app.model.RecordedDeviceMetadata
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TelemetrySample
import com.bayride.app.model.TrailRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class FitFileEncoderTest {
    private data class DecodedMessage(
        val globalMessageNum: Int,
        val fields: Map<Int, ByteArray>
    )

    private data class FieldSpec(
        val num: Int,
        val size: Int,
        val baseType: Int
    )

    private data class DefSpec(
        val globalMessageNum: Int,
        val fields: List<FieldSpec>
    )

    @Test
    fun encodeAndDecodeRoundtripWithValidCRCs() {
        val startMillis = 1_750_000_000_000L
        val s1 = TelemetrySample(
            timestampEpochMillis = startMillis,
            elapsedSeconds = 0.0,
            latitude = 37.8324,
            longitude = -122.4800,
            elevationMeters = 80.0,
            distanceMeters = 0.0,
            speedMetersPerSecond = 6.5,
            powerWatts = 245,
            cadenceRPM = 88.0,
            heartRateBPM = 152,
            gradePercent = 6.2,
            commandedTiltPercent = 6.2,
            caloriesAccumulated = 0.0
        )
        val s2 = TelemetrySample(
            timestampEpochMillis = startMillis + 10_000L,
            elapsedSeconds = 10.0,
            latitude = 37.8295,
            longitude = -122.4892,
            elevationMeters = 140.0,
            distanceMeters = 65.0,
            speedMetersPerSecond = 7.2,
            powerWatts = 290,
            cadenceRPM = 92.0,
            heartRateBPM = 164,
            gradePercent = 8.5,
            commandedTiltPercent = 8.5,
            caloriesAccumulated = 3.0
        )
        val ride = RideRecord(
            id = UUID.randomUUID().toString(),
            routeId = "hawk_hill",
            routeName = "Hawk Hill Climb",
            workoutName = null,
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 10_000L,
            elapsedSeconds = 10.0,
            movingSeconds = 10.0,
            totalDistanceMeters = 65.0,
            totalElevationGainMeters = 60.0,
            totalElevationLossMeters = 0.0,
            averagePowerWatts = 268,
            maxPowerWatts = 290,
            normalizedPowerWatts = 271,
            averageCadenceRPM = 90.0,
            maxCadenceRPM = 92.0,
            averageHeartRateBPM = 158,
            maxHeartRateBPM = 164,
            averageSpeedMPS = 6.85,
            maxSpeedMPS = 7.2,
            totalCalories = 3.0,
            intensityFactor = 1.08,
            tss = 0.3,
            samples = listOf(s1, s2),
            savedToHealth = false,
            healthSessionId = null,
            stravaActivityId = null,
            fitFileName = null,
            usedSimulator = false
        )

        val bytes = FitFileEncoder.encode(ride)
        assertTrue(bytes.size > 16)

        // 1. Validate 14-byte header and header CRC-16
        assertEquals(14, bytes[0].toInt() and 0xFF)
        assertEquals(FitFileEncoder.PROTOCOL_VERSION, bytes[1].toInt() and 0xFF)
        assertEquals(FitFileEncoder.PROFILE_VERSION, readUInt16LE(bytes, 2))
        assertEquals(".FIT", String(bytes, 8, 4, Charsets.US_ASCII))
        val dataSize = readUInt32LE(bytes, 4).toInt()
        assertEquals(bytes.size, 14 + dataSize + 2)

        val expectedHeaderCrc = FitFileEncoder.crc16(bytes, start = 0, end = 12)
        val actualHeaderCrc = readUInt16LE(bytes, 12)
        assertEquals("Header CRC-16 mismatch", expectedHeaderCrc, actualHeaderCrc)

        // 2. Validate trailing file CRC-16
        val expectedFileCrc = FitFileEncoder.crc16(bytes, start = 0, end = 14 + dataSize)
        val actualFileCrc = readUInt16LE(bytes, 14 + dataSize)
        assertEquals("File CRC-16 mismatch", expectedFileCrc, actualFileCrc)

        // 3. Decode all definition & data messages
        val messages = decodeMessages(bytes.copyOfRange(14, 14 + dataSize))
        val globalIds = messages.map { it.globalMessageNum }.toSet()
        assertEquals(setOf(0, 49, 21, 20, 19, 18, 34), globalIds)

        // file_id & file_creator
        val fileId = messages.first { it.globalMessageNum == 0 }.fields
        assertEquals(4, fileId[0]!![0].toInt() and 0xFF) // activity
        assertEquals(255, readUInt16LE(fileId[1]!!, 0))
        assertEquals(1, readUInt16LE(fileId[2]!!, 0))
        assertEquals(100_001L, readUInt32LE(fileId[3]!!, 0))
        assertEquals(FitFileEncoder.garminTimestamp(startMillis), readUInt32LE(fileId[4]!!, 0))

        val fileCreator = messages.first { it.globalMessageNum == 49 }.fields
        assertEquals(100, readUInt16LE(fileCreator[0]!!, 0))

        // events (timer start & stop_all)
        val events = messages.filter { it.globalMessageNum == 21 }
        assertEquals(2, events.size)
        assertEquals(0, events[0].fields[1]!![0].toInt() and 0xFF) // start
        assertEquals(4, events[1].fields[1]!![0].toInt() and 0xFF) // stop_all

        // 4. Verify record message (Global 20) roundtrip
        val records = messages.filter { it.globalMessageNum == 20 }
        assertEquals(2, records.size)
        val r0 = records[0].fields
        val latDeg = readInt32LE(r0[0]!!, 0) * 180.0 / 2_147_483_648.0
        val lonDeg = readInt32LE(r0[1]!!, 0) * 180.0 / 2_147_483_648.0
        assertEquals(s1.latitude, latDeg, 0.0001)
        assertEquals(s1.longitude, lonDeg, 0.0001)
        assertEquals(152, r0[3]!![0].toInt() and 0xFF) // HR
        assertEquals(88, r0[4]!![0].toInt() and 0xFF)  // Cadence
        assertEquals(245, readUInt16LE(r0[7]!!, 0))    // Power
        assertEquals(80.0, readUInt16LE(r0[2]!!, 0) / 5.0 - 500.0, 0.25) // Altitude
        assertEquals(80.0, readUInt32LE(r0[78]!!, 0) / 5.0 - 500.0, 0.25) // Enhanced Altitude
        assertEquals(6.5, readUInt16LE(r0[6]!!, 0) / 1000.0, 0.01) // Speed
        assertEquals(6.5, readUInt32LE(r0[73]!!, 0) / 1000.0, 0.01) // Enhanced Speed
        assertEquals(6.2, readInt16LE(r0[9]!!, 0) / 100.0, 0.01) // Grade

        val r1 = records[1].fields
        assertEquals(65.0, readUInt32LE(r1[5]!!, 0) / 100.0, 0.05) // Distance

        // 5. Verify lap message (Global 19): avg_power=19, max_power=20, total_ascent=21, total_descent=22
        val lap = messages.firstOrNull { it.globalMessageNum == 19 }?.fields
        assertNotNull(lap)
        assertEquals(268, readUInt16LE(lap!![19]!!, 0))
        assertEquals(290, readUInt16LE(lap[20]!!, 0))
        assertEquals(60, readUInt16LE(lap[21]!!, 0))
        assertEquals(0, readUInt16LE(lap[22]!!, 0))
        assertEquals(FitFileEncoder.degreesToSemicircles(s1.latitude), readInt32LE(lap[3]!!, 0))
        assertEquals(FitFileEncoder.degreesToSemicircles(s2.longitude), readInt32LE(lap[6]!!, 0))

        // 6. Verify session message (Global 18): sport=2, sub_sport=58, avg_power=20, max_power=21, total_ascent=22, total_descent=23, normalized_power=34
        val session = messages.firstOrNull { it.globalMessageNum == 18 }?.fields
        assertNotNull(session)
        assertEquals(2, session!![5]!![0].toInt() and 0xFF)   // cycling
        assertEquals(58, session[6]!![0].toInt() and 0xFF)    // virtual_activity
        assertEquals(268, readUInt16LE(session[20]!!, 0))
        assertEquals(290, readUInt16LE(session[21]!!, 0))
        assertEquals(60, readUInt16LE(session[22]!!, 0))
        assertEquals(0, readUInt16LE(session[23]!!, 0))
        assertEquals(271, readUInt16LE(session[34]!!, 0))

        // 7. Verify activity message (Global 34) with local_timestamp
        val activity = messages.firstOrNull { it.globalMessageNum == 34 }?.fields
        assertNotNull(activity)
        assertEquals(1, readUInt16LE(activity!![1]!!, 0)) // num_sessions
        assertEquals(0, activity[2]!![0].toInt() and 0xFF) // manual
        assertEquals(26, activity[3]!![0].toInt() and 0xFF) // activity
        assertEquals(1, activity[4]!![0].toInt() and 0xFF) // stop
        assertTrue(activity.containsKey(5)) // local_timestamp
    }

    @Test
    fun encodeEmptySamplesProducesValidFitFile() {
        val startMillis = 1_750_000_000_000L
        val ride = RideRecord(
            id = UUID.randomUUID().toString(),
            routeId = "empty",
            routeName = "Empty Ride",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 60_000L,
            elapsedSeconds = 60.0,
            movingSeconds = 0.0,
            totalDistanceMeters = 0.0,
            totalElevationGainMeters = 0.0,
            totalElevationLossMeters = 0.0,
            averagePowerWatts = 0,
            maxPowerWatts = 0,
            normalizedPowerWatts = 0,
            averageCadenceRPM = 0.0,
            maxCadenceRPM = 0.0,
            averageHeartRateBPM = null,
            maxHeartRateBPM = null,
            averageSpeedMPS = 0.0,
            maxSpeedMPS = 0.0,
            totalCalories = 0.0,
            intensityFactor = 0.0,
            tss = 0.0,
            samples = emptyList()
        )

        val bytes = FitFileEncoder.encode(ride)
        val dataSize = readUInt32LE(bytes, 4).toInt()
        assertEquals(bytes.size, 14 + dataSize + 2)
        assertEquals(FitFileEncoder.crc16(bytes, 0, 12), readUInt16LE(bytes, 12))
        assertEquals(FitFileEncoder.crc16(bytes, 0, 14 + dataSize), readUInt16LE(bytes, 14 + dataSize))

        val messages = decodeMessages(bytes.copyOfRange(14, 14 + dataSize))
        assertEquals(0, messages.count { it.globalMessageNum == 20 })
        val session = messages.first { it.globalMessageNum == 18 }.fields
        assertEquals(0xFF, session[16]!![0].toInt() and 0xFF) // invalid HR marker
        assertEquals(0xFF, session[17]!![0].toInt() and 0xFF)
    }

    @Test
    fun encodeCourseProducesValidCourseFitFile() {
        val route = TrailRoute(
            id = "test_course",
            name = "Hawk Hill Test",
            region = "Marin",
            subtitle = "Test",
            description = "Test route",
            difficulty = RouteDifficulty.moderate,
            surfaceType = SurfaceType.pavedSmooth,
            totalDistanceMeters = 1000.0,
            totalElevationGainMeters = 80.0,
            totalElevationLossMeters = 10.0,
            maxGradePercent = 8.0,
            averageGradePercent = 7.0,
            points = listOf(
                RoutePoint(37.8324, -122.4800, 80.0, 0.0, 6.0, 250.0),
                RoutePoint(37.8295, -122.4892, 160.0, 1000.0, 8.0, 260.0)
            )
        )
        val bytes = FitFileEncoder.encodeCourse(route)
        val dataSize = readUInt32LE(bytes, 4).toInt()
        assertEquals(FitFileEncoder.crc16(bytes, 0, 12), readUInt16LE(bytes, 12))
        assertEquals(FitFileEncoder.crc16(bytes, 0, 14 + dataSize), readUInt16LE(bytes, 14 + dataSize))

        val messages = decodeMessages(bytes.copyOfRange(14, 14 + dataSize))
        val fileId = messages.first { it.globalMessageNum == 0 }.fields
        assertEquals(6, fileId[0]!![0].toInt() and 0xFF) // course
        assertEquals(2, messages.count { it.globalMessageNum == 20 })
        assertTrue(messages.any { it.globalMessageNum == 31 })
    }

    @Test
    fun nullHeartRateEncodesInvalidByte() {
        val startMillis = 1_750_000_000_000L
        val ride = RideRecord(
            id = UUID.randomUUID().toString(),
            routeId = "no_hr",
            routeName = "No HR Ride",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 1_000L,
            elapsedSeconds = 1.0,
            movingSeconds = 1.0,
            totalDistanceMeters = 7.0,
            totalElevationGainMeters = 0.0,
            totalElevationLossMeters = 0.0,
            averagePowerWatts = 200,
            maxPowerWatts = 200,
            normalizedPowerWatts = 200,
            averageCadenceRPM = 85.0,
            maxCadenceRPM = 85.0,
            averageHeartRateBPM = null,
            maxHeartRateBPM = null,
            averageSpeedMPS = 7.0,
            maxSpeedMPS = 7.0,
            totalCalories = 1.0,
            intensityFactor = 0.8,
            tss = 0.1,
            samples = listOf(
                TelemetrySample(
                    timestampEpochMillis = startMillis,
                    elapsedSeconds = 0.0,
                    latitude = 37.8,
                    longitude = -122.4,
                    elevationMeters = 10.0,
                    distanceMeters = 0.0,
                    speedMetersPerSecond = 7.0,
                    powerWatts = 200,
                    cadenceRPM = 85.0,
                    heartRateBPM = null,
                    gradePercent = -3.5,
                    commandedTiltPercent = -3.5,
                    caloriesAccumulated = 0.0
                )
            )
        )
        val bytes = FitFileEncoder.encode(ride)
        val dataSize = readUInt32LE(bytes, 4).toInt()
        val messages = decodeMessages(bytes.copyOfRange(14, 14 + dataSize))
        val rec = messages.first { it.globalMessageNum == 20 }.fields
        assertEquals(0xFF, rec[3]!![0].toInt() and 0xFF)
        assertEquals(-3.5, readInt16LE(rec[9]!!, 0) / 100.0, 0.01)
    }

    @Test
    fun encodeEmitsDeviceInfoWhenConnectedDevicesPresent() {
        val startMillis = 1_750_000_000_000L
        val ride = RideRecord(
            id = UUID.randomUUID().toString(),
            routeId = "with_devices",
            routeName = "Device Info Ride",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 10_000L,
            elapsedSeconds = 10.0,
            movingSeconds = 10.0,
            totalDistanceMeters = 70.0,
            totalElevationGainMeters = 5.0,
            totalElevationLossMeters = 0.0,
            averagePowerWatts = 220,
            maxPowerWatts = 240,
            normalizedPowerWatts = 222,
            averageCadenceRPM = 86.0,
            maxCadenceRPM = 88.0,
            averageSpeedMPS = 7.0,
            maxSpeedMPS = 7.5,
            totalCalories = 2.5,
            intensityFactor = 0.9,
            tss = 0.2,
            samples = emptyList(),
            connectedDevices = listOf(
                RecordedDeviceMetadata(
                    id = "trainer-1",
                    name = "Garmin Tacx NEO 2T",
                    category = DeviceCategory.smartTrainer,
                    protocolUsed = DeviceProtocolKind.ftms,
                    manufacturer = "Garmin Tacx",
                    model = "NEO 2T",
                    firmwareVersion = "2.6.0",
                    fitManufacturerID = 89
                )
            )
        )
        val bytes = FitFileEncoder.encode(ride)
        val dataSize = readUInt32LE(bytes, 4).toInt()
        assertEquals(FitFileEncoder.crc16(bytes, 0, 12), readUInt16LE(bytes, 12))
        assertEquals(FitFileEncoder.crc16(bytes, 0, 14 + dataSize), readUInt16LE(bytes, 14 + dataSize))

        val messages = decodeMessages(bytes.copyOfRange(14, 14 + dataSize))
        val deviceInfo = messages.filter { it.globalMessageNum == 23 }
        assertEquals(1, deviceInfo.size)
        val fields = deviceInfo[0].fields
        assertEquals(0, fields[0]!![0].toInt() and 0xFF) // device_index
        assertEquals(89, readUInt16LE(fields[2]!!, 0))    // manufacturer
        assertEquals(0xFFFF, readUInt16LE(fields[4]!!, 0)) // product unknown
        assertEquals(206, readUInt16LE(fields[5]!!, 0))   // software_version 2.6 => 206
    }

    @Test
    fun parseFirmwareVersionScaledHandlesFormats() {
        assertEquals(0xFFFF, FitFileEncoder.parseFirmwareVersionScaled(null))
        assertEquals(0xFFFF, FitFileEncoder.parseFirmwareVersionScaled(""))
        assertEquals(100, FitFileEncoder.parseFirmwareVersionScaled("1"))
        assertEquals(206, FitFileEncoder.parseFirmwareVersionScaled("2.6.1"))
        assertEquals(342, FitFileEncoder.parseFirmwareVersionScaled("v3.42"))
    }

    // MARK: - Minimal FIT Binary Decoder Helper

    private fun decodeMessages(bytes: ByteArray): List<DecodedMessage> {
        val defs = mutableMapOf<Int, DefSpec>()
        val out = mutableListOf<DecodedMessage>()
        var offset = 0

        while (offset < bytes.size) {
            val header = bytes[offset].toInt() and 0xFF
            offset += 1
            val local = header and 0x0F
            val isDefinition = (header and 0x40) != 0
            if (isDefinition) {
                offset += 1 // reserved
                val arch = bytes[offset].toInt() and 0xFF
                assertEquals("Expected little-endian architecture", 0, arch)
                offset += 1
                val global = readUInt16LE(bytes, offset)
                offset += 2
                val count = bytes[offset].toInt() and 0xFF
                offset += 1
                val fields = mutableListOf<FieldSpec>()
                repeat(count) {
                    fields.add(
                        FieldSpec(
                            num = bytes[offset].toInt() and 0xFF,
                            size = bytes[offset + 1].toInt() and 0xFF,
                            baseType = bytes[offset + 2].toInt() and 0xFF
                        )
                    )
                    offset += 3
                }
                defs[local] = DefSpec(globalMessageNum = global, fields = fields)
            } else {
                val def = defs[local] ?: error("Missing definition for local message $local")
                val fieldMap = mutableMapOf<Int, ByteArray>()
                for (f in def.fields) {
                    fieldMap[f.num] = bytes.copyOfRange(offset, offset + f.size)
                    offset += f.size
                }
                out.add(DecodedMessage(globalMessageNum = def.globalMessageNum, fields = fieldMap))
            }
        }
        return out
    }

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readInt16LE(bytes: ByteArray, offset: Int): Int {
        val raw = readUInt16LE(bytes, offset)
        return raw.toShort().toInt()
    }

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Long {
        return (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
    }

    private fun readInt32LE(bytes: ByteArray, offset: Int): Int {
        return readUInt32LE(bytes, offset).toInt()
    }
}
