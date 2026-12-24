package com.bayride.app.integrations

import com.bayride.app.model.RideRecord
import com.bayride.app.model.TrailRoute
import java.io.ByteArrayOutputStream
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-Kotlin Garmin FIT 2.0 binary file encoder for Strava & third-party exports.
 * Matches iOS `FITFileEncoder.swift` byte-for-byte.
 */
object FitFileEncoder {
    /** Seconds between Unix epoch (1970-01-01T00:00:00Z) and Garmin FIT epoch (1989-12-31T00:00:00Z). */
    const val GARMIN_EPOCH_OFFSET: Long = 631_065_600L
    const val PROTOCOL_VERSION: Int = 0x20 // 2.0
    const val PROFILE_VERSION: Int = 2140  // 21.40

    private val CRC_TABLE = intArrayOf(
        0x0000, 0xCC01, 0xD801, 0x1400, 0xF001, 0x3C00, 0x2800, 0xE401,
        0xA001, 0x6C00, 0x7800, 0xB401, 0x5000, 0x9C01, 0x8801, 0x4400
    )

    data class FieldDef(
        val num: Int,
        val size: Int,
        val baseType: Int
    )

    fun crc16(bytes: ByteArray, start: Int = 0, end: Int = bytes.size, initial: Int = 0): Int {
        var crc = initial and 0xFFFF
        for (i in start until end) {
            val byte = bytes[i].toInt() and 0xFF
            var tmp = CRC_TABLE[crc and 0x0F]
            crc = (crc ushr 4) and 0x0FFF
            crc = crc xor tmp xor CRC_TABLE[byte and 0x0F]

            tmp = CRC_TABLE[crc and 0x0F]
            crc = (crc ushr 4) and 0x0FFF
            crc = crc xor tmp xor CRC_TABLE[(byte ushr 4) and 0x0F]
        }
        return crc and 0xFFFF
    }

    fun garminTimestamp(epochMillis: Long): Long {
        val secs = (epochMillis / 1000.0) - GARMIN_EPOCH_OFFSET.toDouble()
        return secs.roundToLong().coerceIn(0L, 0xFFFF_FFFFL)
    }

    fun degreesToSemicircles(degrees: Double): Int {
        val scaled = (degrees * 2_147_483_648.0 / 180.0).roundToLong()
        return scaled.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }

    fun encode(ride: RideRecord): ByteArray {
        val payload = ByteArrayOutputStream(max(512, ride.samples.size * 34))

        val startTS = garminTimestamp(ride.startEpochMillis)
        val endTS = garminTimestamp(ride.endEpochMillis)
        val tzOffsetSeconds = (TimeZone.getDefault().getOffset(ride.endEpochMillis) / 1000L)
        val localEndTS = (endTS + tzOffsetSeconds).coerceIn(0L, 0xFFFF_FFFFL)

        // 0: file_id (Global 0)
        appendDefinition(
            local = 0,
            global = 0,
            fields = listOf(
                FieldDef(num = 0, size = 1, baseType = 0x00), // type (enum)
                FieldDef(num = 1, size = 2, baseType = 0x84), // manufacturer (uint16)
                FieldDef(num = 2, size = 2, baseType = 0x84), // product (uint16)
                FieldDef(num = 3, size = 4, baseType = 0x8C), // serial_number (uint32z)
                FieldDef(num = 4, size = 4, baseType = 0x86)  // time_created (uint32)
            ),
            out = payload
        )
        payload.write(0x00)                  // data header local 0
        payload.write(4)                     // file = activity
        appendUInt16LE(255, payload)         // manufacturer = development
        appendUInt16LE(1, payload)           // product = 1
        appendUInt32LE(100_001L, payload)    // serial_number
        appendUInt32LE(startTS, payload)

        // 1: file_creator (Global 49)
        appendDefinition(
            local = 1,
            global = 49,
            fields = listOf(
                FieldDef(num = 0, size = 2, baseType = 0x84) // software_version (uint16)
            ),
            out = payload
        )
        payload.write(0x01)
        appendUInt16LE(100, payload)

        // 2: event (Global 21) - timer start
        appendDefinition(
            local = 2,
            global = 21,
            fields = listOf(
                FieldDef(num = 253, size = 4, baseType = 0x86), // timestamp
                FieldDef(num = 0, size = 1, baseType = 0x00),   // event (0 = timer)
                FieldDef(num = 1, size = 1, baseType = 0x00),   // event_type (0 = start, 4 = stop_all)
                FieldDef(num = 4, size = 1, baseType = 0x02)    // event_group (uint8)
            ),
            out = payload
        )
        payload.write(0x02)
        appendUInt32LE(startTS, payload)
        payload.write(0) // timer
        payload.write(0) // start
        payload.write(0) // group

        // 3: record (Global 20)
        appendDefinition(
            local = 3,
            global = 20,
            fields = listOf(
                FieldDef(num = 253, size = 4, baseType = 0x86), // timestamp (uint32)
                FieldDef(num = 0, size = 4, baseType = 0x85),   // position_lat (sint32)
                FieldDef(num = 1, size = 4, baseType = 0x85),   // position_long (sint32)
                FieldDef(num = 2, size = 2, baseType = 0x84),   // altitude (uint16, scale 5, offset 500)
                FieldDef(num = 3, size = 1, baseType = 0x02),   // heart_rate (uint8)
                FieldDef(num = 4, size = 1, baseType = 0x02),   // cadence (uint8)
                FieldDef(num = 5, size = 4, baseType = 0x86),   // distance (uint32, scale 100)
                FieldDef(num = 6, size = 2, baseType = 0x84),   // speed (uint16, scale 1000)
                FieldDef(num = 7, size = 2, baseType = 0x84),   // power (uint16)
                FieldDef(num = 9, size = 2, baseType = 0x83),   // grade (sint16, scale 100)
                FieldDef(num = 73, size = 4, baseType = 0x86),  // enhanced_speed (uint32, scale 1000)
                FieldDef(num = 78, size = 4, baseType = 0x86)   // enhanced_altitude (uint32, scale 5, offset 500)
            ),
            out = payload
        )

        for (sample in ride.samples) {
            val ts = garminTimestamp(sample.timestampEpochMillis)
            val latSemi = degreesToSemicircles(sample.latitude)
            val lonSemi = degreesToSemicircles(sample.longitude)
            val altScaled = max(0.0, (sample.elevationMeters + 500.0) * 5.0)
            val altU16 = altScaled.roundToLong().coerceIn(0L, 0xFFFEL).toInt()
            val altU32 = altScaled.roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
            val hrByte = sample.heartRateBPM?.coerceIn(1, 254) ?: 0xFF
            val cadByte = sample.cadenceRPM.roundToInt().coerceIn(0, 254)
            val distScaled = (sample.distanceMeters * 100.0).roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
            val spdScaled = max(0.0, sample.speedMetersPerSecond * 1000.0)
            val spdU16 = spdScaled.roundToLong().coerceIn(0L, 0xFFFEL).toInt()
            val spdU32 = spdScaled.roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
            val pwrU16 = sample.powerWatts.coerceIn(0, 0xFFFE)
            val gradeRaw = (sample.gradePercent * 100.0).roundToLong().coerceIn(-32767L, 32767L).toInt()

            payload.write(0x03)
            appendUInt32LE(ts, payload)
            appendInt32LE(latSemi, payload)
            appendInt32LE(lonSemi, payload)
            appendUInt16LE(altU16, payload)
            payload.write(hrByte)
            payload.write(cadByte)
            appendUInt32LE(distScaled, payload)
            appendUInt16LE(spdU16, payload)
            appendUInt16LE(pwrU16, payload)
            appendInt16LE(gradeRaw, payload)
            appendUInt32LE(spdU32, payload)
            appendUInt32LE(altU32, payload)
        }

        // 2: event - timer stop_all
        payload.write(0x02)
        appendUInt32LE(endTS, payload)
        payload.write(0) // timer
        payload.write(4) // stop_all
        payload.write(0)

        // Common summary values
        val firstSample = ride.samples.firstOrNull()
        val lastSample = ride.samples.lastOrNull()
        val startLat = degreesToSemicircles(firstSample?.latitude ?: 0.0)
        val startLon = degreesToSemicircles(firstSample?.longitude ?: 0.0)
        val endLat = degreesToSemicircles(lastSample?.latitude ?: 0.0)
        val endLon = degreesToSemicircles(lastSample?.longitude ?: 0.0)
        val elapsedMs = (ride.elapsedSeconds * 1000.0).roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
        val timerMs = (ride.movingSeconds * 1000.0).roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
        val totalDistCm = (ride.totalDistanceMeters * 100.0).roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
        val totalCal = ride.totalCalories.roundToLong().coerceIn(0L, 0xFFFEL).toInt()
        val avgSpd = (ride.averageSpeedMPS * 1000.0).roundToLong().coerceIn(0L, 0xFFFEL).toInt()
        val maxSpd = (ride.maxSpeedMPS * 1000.0).roundToLong().coerceIn(0L, 0xFFFEL).toInt()
        val avgHR = ride.averageHeartRateBPM?.coerceIn(1, 254) ?: 0xFF
        val maxHR = ride.maxHeartRateBPM?.coerceIn(1, 254) ?: 0xFF
        val avgCad = ride.averageCadenceRPM.roundToInt().coerceIn(0, 254)
        val maxCad = ride.maxCadenceRPM.roundToInt().coerceIn(0, 254)
        val avgPwr = ride.averagePowerWatts.coerceIn(0, 0xFFFE)
        val maxPwr = ride.maxPowerWatts.coerceIn(0, 0xFFFE)
        val totalAscent = ride.totalElevationGainMeters.roundToLong().coerceIn(0L, 0xFFFEL).toInt()
        val totalDescent = ride.totalElevationLossMeters.roundToLong().coerceIn(0L, 0xFFFEL).toInt()
        val normPwr = ride.normalizedPowerWatts.coerceIn(0, 0xFFFE)

        // 4: lap (Global 19) — NOTE: avg_power=19, max_power=20, total_ascent=21, total_descent=22
        appendDefinition(
            local = 4,
            global = 19,
            fields = listOf(
                FieldDef(num = 254, size = 2, baseType = 0x84), // message_index
                FieldDef(num = 253, size = 4, baseType = 0x86), // timestamp
                FieldDef(num = 2, size = 4, baseType = 0x86),   // start_time
                FieldDef(num = 3, size = 4, baseType = 0x85),   // start_position_lat
                FieldDef(num = 4, size = 4, baseType = 0x85),   // start_position_long
                FieldDef(num = 5, size = 4, baseType = 0x85),   // end_position_lat
                FieldDef(num = 6, size = 4, baseType = 0x85),   // end_position_long
                FieldDef(num = 7, size = 4, baseType = 0x86),   // total_elapsed_time
                FieldDef(num = 8, size = 4, baseType = 0x86),   // total_timer_time
                FieldDef(num = 9, size = 4, baseType = 0x86),   // total_distance
                FieldDef(num = 11, size = 2, baseType = 0x84),  // total_calories
                FieldDef(num = 13, size = 2, baseType = 0x84),  // avg_speed
                FieldDef(num = 14, size = 2, baseType = 0x84),  // max_speed
                FieldDef(num = 15, size = 1, baseType = 0x02),  // avg_heart_rate
                FieldDef(num = 16, size = 1, baseType = 0x02),  // max_heart_rate
                FieldDef(num = 17, size = 1, baseType = 0x02),  // avg_cadence
                FieldDef(num = 18, size = 1, baseType = 0x02),  // max_cadence
                FieldDef(num = 19, size = 2, baseType = 0x84),  // avg_power
                FieldDef(num = 20, size = 2, baseType = 0x84),  // max_power
                FieldDef(num = 21, size = 2, baseType = 0x84),  // total_ascent
                FieldDef(num = 22, size = 2, baseType = 0x84),  // total_descent
                FieldDef(num = 28, size = 1, baseType = 0x00)   // lap_trigger (7 = session_end)
            ),
            out = payload
        )
        payload.write(0x04)
        appendUInt16LE(0, payload)
        appendUInt32LE(endTS, payload)
        appendUInt32LE(startTS, payload)
        appendInt32LE(startLat, payload)
        appendInt32LE(startLon, payload)
        appendInt32LE(endLat, payload)
        appendInt32LE(endLon, payload)
        appendUInt32LE(elapsedMs, payload)
        appendUInt32LE(timerMs, payload)
        appendUInt32LE(totalDistCm, payload)
        appendUInt16LE(totalCal, payload)
        appendUInt16LE(avgSpd, payload)
        appendUInt16LE(maxSpd, payload)
        payload.write(avgHR)
        payload.write(maxHR)
        payload.write(avgCad)
        payload.write(maxCad)
        appendUInt16LE(avgPwr, payload)
        appendUInt16LE(maxPwr, payload)
        appendUInt16LE(totalAscent, payload)
        appendUInt16LE(totalDescent, payload)
        payload.write(7) // session_end

        // 5: session (Global 18) — NOTE: avg_power=20, max_power=21, total_ascent=22, total_descent=23
        appendDefinition(
            local = 5,
            global = 18,
            fields = listOf(
                FieldDef(num = 254, size = 2, baseType = 0x84), // message_index
                FieldDef(num = 253, size = 4, baseType = 0x86), // timestamp
                FieldDef(num = 2, size = 4, baseType = 0x86),   // start_time
                FieldDef(num = 5, size = 1, baseType = 0x00),   // sport (2 = cycling)
                FieldDef(num = 6, size = 1, baseType = 0x00),   // sub_sport (58 = virtual_activity)
                FieldDef(num = 7, size = 4, baseType = 0x86),   // total_elapsed_time
                FieldDef(num = 8, size = 4, baseType = 0x86),   // total_timer_time
                FieldDef(num = 9, size = 4, baseType = 0x86),   // total_distance
                FieldDef(num = 11, size = 2, baseType = 0x84),  // total_calories
                FieldDef(num = 14, size = 2, baseType = 0x84),  // avg_speed
                FieldDef(num = 15, size = 2, baseType = 0x84),  // max_speed
                FieldDef(num = 16, size = 1, baseType = 0x02),  // avg_heart_rate
                FieldDef(num = 17, size = 1, baseType = 0x02),  // max_heart_rate
                FieldDef(num = 18, size = 1, baseType = 0x02),  // avg_cadence
                FieldDef(num = 19, size = 1, baseType = 0x02),  // max_cadence
                FieldDef(num = 20, size = 2, baseType = 0x84),  // avg_power
                FieldDef(num = 21, size = 2, baseType = 0x84),  // max_power
                FieldDef(num = 22, size = 2, baseType = 0x84),  // total_ascent
                FieldDef(num = 23, size = 2, baseType = 0x84),  // total_descent
                FieldDef(num = 25, size = 2, baseType = 0x84),  // first_lap_index
                FieldDef(num = 26, size = 2, baseType = 0x84),  // num_laps
                FieldDef(num = 34, size = 2, baseType = 0x84)   // normalized_power
            ),
            out = payload
        )
        payload.write(0x05)
        appendUInt16LE(0, payload)
        appendUInt32LE(endTS, payload)
        appendUInt32LE(startTS, payload)
        payload.write(2)  // cycling
        payload.write(58) // virtual_activity
        appendUInt32LE(elapsedMs, payload)
        appendUInt32LE(timerMs, payload)
        appendUInt32LE(totalDistCm, payload)
        appendUInt16LE(totalCal, payload)
        appendUInt16LE(avgSpd, payload)
        appendUInt16LE(maxSpd, payload)
        payload.write(avgHR)
        payload.write(maxHR)
        payload.write(avgCad)
        payload.write(maxCad)
        appendUInt16LE(avgPwr, payload)
        appendUInt16LE(maxPwr, payload)
        appendUInt16LE(totalAscent, payload)
        appendUInt16LE(totalDescent, payload)
        appendUInt16LE(0, payload)
        appendUInt16LE(1, payload)
        appendUInt16LE(normPwr, payload)

        // 6: activity (Global 34)
        appendDefinition(
            local = 6,
            global = 34,
            fields = listOf(
                FieldDef(num = 253, size = 4, baseType = 0x86), // timestamp
                FieldDef(num = 0, size = 4, baseType = 0x86),   // total_timer_time
                FieldDef(num = 1, size = 2, baseType = 0x84),   // num_sessions
                FieldDef(num = 2, size = 1, baseType = 0x00),   // type (0 = manual)
                FieldDef(num = 3, size = 1, baseType = 0x00),   // event (26 = activity)
                FieldDef(num = 4, size = 1, baseType = 0x00),   // event_type (1 = stop)
                FieldDef(num = 5, size = 4, baseType = 0x86)    // local_timestamp
            ),
            out = payload
        )
        payload.write(0x06)
        appendUInt32LE(endTS, payload)
        appendUInt32LE(timerMs, payload)
        appendUInt16LE(1, payload)
        payload.write(0)  // manual
        payload.write(26) // activity
        payload.write(1)  // stop
        appendUInt32LE(localEndTS, payload)

        // 7: device_info (Global 23) — emitted ONLY when connectedDevices is non-empty
        // to preserve exact message set compatibility for rides without recorded device metadata.
        val devices = ride.connectedDevices
        if (devices.isNotEmpty()) {
            appendDefinition(
                local = 7,
                global = 23,
                fields = listOf(
                    FieldDef(num = 253, size = 4, baseType = 0x86), // timestamp (uint32)
                    FieldDef(num = 0, size = 1, baseType = 0x02),   // device_index (uint8)
                    FieldDef(num = 2, size = 2, baseType = 0x84),   // manufacturer (uint16)
                    FieldDef(num = 4, size = 2, baseType = 0x84),   // product (uint16)
                    FieldDef(num = 5, size = 2, baseType = 0x84)    // software_version (uint16, scale 100)
                ),
                out = payload
            )
            for ((index, device) in devices.withIndex()) {
                payload.write(0x07)
                appendUInt32LE(startTS, payload)
                payload.write(min(254, index))
                appendUInt16LE(device.fitManufacturerID ?: 255, payload)
                appendUInt16LE(0xFFFF, payload) // product unknown
                appendUInt16LE(parseFirmwareVersionScaled(device.firmwareVersion), payload)
            }
        }

        return finalizeFitFile(payload.toByteArray())
    }

    /** Encodes a TrailRoute as a valid binary Garmin FIT 2.0 Course file (file type 6). */
    fun encodeCourse(route: TrailRoute): ByteArray {
        val payload = ByteArrayOutputStream(max(256, route.points.size * 28))

        val startEpochMillis = 1_750_000_000_000L
        val startTS = garminTimestamp(startEpochMillis)

        // 0: file_id (Global 0) — type 6 = course
        appendDefinition(
            local = 0,
            global = 0,
            fields = listOf(
                FieldDef(num = 0, size = 1, baseType = 0x00), // type (enum)
                FieldDef(num = 1, size = 2, baseType = 0x84), // manufacturer (uint16)
                FieldDef(num = 2, size = 2, baseType = 0x84), // product (uint16)
                FieldDef(num = 3, size = 4, baseType = 0x8C), // serial_number (uint32z)
                FieldDef(num = 4, size = 4, baseType = 0x86)  // time_created (uint32)
            ),
            out = payload
        )
        payload.write(0x00)
        payload.write(6) // file = course
        appendUInt16LE(255, payload)
        appendUInt16LE(1, payload)
        appendUInt32LE(100_001L, payload)
        appendUInt32LE(startTS, payload)

        // 1: course (Global 31)
        val nameByteCount = 32
        appendDefinition(
            local = 1,
            global = 31,
            fields = listOf(
                FieldDef(num = 5, size = nameByteCount, baseType = 0x07), // name (string, null-padded)
                FieldDef(num = 4, size = 1, baseType = 0x00)              // sport (enum: 2 = cycling)
            ),
            out = payload
        )
        payload.write(0x01)
        appendFixedUtf8String(route.name, nameByteCount, payload)
        payload.write(2) // cycling

        // 2: event (Global 21) — timer start
        appendDefinition(
            local = 2,
            global = 21,
            fields = listOf(
                FieldDef(num = 253, size = 4, baseType = 0x86),
                FieldDef(num = 0, size = 1, baseType = 0x00),
                FieldDef(num = 1, size = 1, baseType = 0x00),
                FieldDef(num = 4, size = 1, baseType = 0x02)
            ),
            out = payload
        )
        payload.write(0x02)
        appendUInt32LE(startTS, payload)
        payload.write(0)
        payload.write(0)
        payload.write(0)

        // 3: record (Global 20)
        appendDefinition(
            local = 3,
            global = 20,
            fields = listOf(
                FieldDef(num = 253, size = 4, baseType = 0x86),
                FieldDef(num = 0, size = 4, baseType = 0x85),
                FieldDef(num = 1, size = 4, baseType = 0x85),
                FieldDef(num = 2, size = 2, baseType = 0x84),
                FieldDef(num = 5, size = 4, baseType = 0x86),
                FieldDef(num = 9, size = 2, baseType = 0x83),
                FieldDef(num = 78, size = 4, baseType = 0x86)
            ),
            out = payload
        )

        var elapsedSeconds = 0.0
        var prevDist = 0.0
        for ((i, pt) in route.points.withIndex()) {
            if (i > 0) {
                val dSeg = max(0.0, pt.distanceMeters - prevDist)
                elapsedSeconds += max(1.0, dSeg / 7.0)
            }
            prevDist = pt.distanceMeters

            val ts = garminTimestamp(startEpochMillis + (elapsedSeconds * 1000.0).roundToLong())
            val latSemi = degreesToSemicircles(pt.latitude)
            val lonSemi = degreesToSemicircles(pt.longitude)
            val altScaled = max(0.0, (pt.elevationMeters + 500.0) * 5.0)
            val altU16 = altScaled.roundToLong().coerceIn(0L, 0xFFFEL).toInt()
            val altU32 = altScaled.roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
            val distScaled = (pt.distanceMeters * 100.0).roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
            val gradeRaw = (pt.gradePercent * 100.0).roundToLong().coerceIn(-32767L, 32767L).toInt()

            payload.write(0x03)
            appendUInt32LE(ts, payload)
            appendInt32LE(latSemi, payload)
            appendInt32LE(lonSemi, payload)
            appendUInt16LE(altU16, payload)
            appendUInt32LE(distScaled, payload)
            appendInt16LE(gradeRaw, payload)
            appendUInt32LE(altU32, payload)
        }

        val endTS = garminTimestamp(startEpochMillis + (elapsedSeconds * 1000.0).roundToLong())

        // 2: event — timer stop_all
        payload.write(0x02)
        appendUInt32LE(endTS, payload)
        payload.write(0)
        payload.write(4)
        payload.write(0)

        // 4: lap (Global 19)
        val firstPt = route.points.firstOrNull()
        val lastPt = route.points.lastOrNull()
        val startLat = degreesToSemicircles(firstPt?.latitude ?: 0.0)
        val startLon = degreesToSemicircles(firstPt?.longitude ?: 0.0)
        val endLat = degreesToSemicircles(lastPt?.latitude ?: 0.0)
        val endLon = degreesToSemicircles(lastPt?.longitude ?: 0.0)
        val elapsedMs = (elapsedSeconds * 1000.0).roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
        val totalDistCm = (route.totalDistanceMeters * 100.0).roundToLong().coerceIn(0L, 0xFFFF_FFFEL)
        val totalAscent = route.totalElevationGainMeters.roundToLong().coerceIn(0L, 0xFFFEL).toInt()
        val totalDescent = route.totalElevationLossMeters.roundToLong().coerceIn(0L, 0xFFFEL).toInt()

        appendDefinition(
            local = 4,
            global = 19,
            fields = listOf(
                FieldDef(num = 254, size = 2, baseType = 0x84),
                FieldDef(num = 253, size = 4, baseType = 0x86),
                FieldDef(num = 2, size = 4, baseType = 0x86),
                FieldDef(num = 3, size = 4, baseType = 0x85),
                FieldDef(num = 4, size = 4, baseType = 0x85),
                FieldDef(num = 5, size = 4, baseType = 0x85),
                FieldDef(num = 6, size = 4, baseType = 0x85),
                FieldDef(num = 7, size = 4, baseType = 0x86),
                FieldDef(num = 8, size = 4, baseType = 0x86),
                FieldDef(num = 9, size = 4, baseType = 0x86),
                FieldDef(num = 21, size = 2, baseType = 0x84),
                FieldDef(num = 22, size = 2, baseType = 0x84)
            ),
            out = payload
        )
        payload.write(0x04)
        appendUInt16LE(0, payload)
        appendUInt32LE(endTS, payload)
        appendUInt32LE(startTS, payload)
        appendInt32LE(startLat, payload)
        appendInt32LE(startLon, payload)
        appendInt32LE(endLat, payload)
        appendInt32LE(endLon, payload)
        appendUInt32LE(elapsedMs, payload)
        appendUInt32LE(elapsedMs, payload)
        appendUInt32LE(totalDistCm, payload)
        appendUInt16LE(totalAscent, payload)
        appendUInt16LE(totalDescent, payload)

        return finalizeFitFile(payload.toByteArray())
    }

    // MARK: - Binary Encoding Helpers

    private fun finalizeFitFile(payload: ByteArray): ByteArray {
        val header = ByteArrayOutputStream(14)
        header.write(14)
        header.write(PROTOCOL_VERSION)
        appendUInt16LE(PROFILE_VERSION, header)
        appendUInt32LE(payload.size.toLong(), header)
        header.write(".FIT".toByteArray(Charsets.US_ASCII))
        val headerBytes12 = header.toByteArray()
        val headerCrc = crc16(headerBytes12)
        appendUInt16LE(headerCrc, header)
        val headerBytes = header.toByteArray()

        val result = ByteArray(14 + payload.size + 2)
        System.arraycopy(headerBytes, 0, result, 0, 14)
        System.arraycopy(payload, 0, result, 14, payload.size)
        val fileCrc = crc16(result, start = 0, end = 14 + payload.size)
        result[14 + payload.size] = (fileCrc and 0xFF).toByte()
        result[14 + payload.size + 1] = ((fileCrc ushr 8) and 0xFF).toByte()
        return result
    }

    private fun appendFixedUtf8String(value: String, length: Int, out: ByteArrayOutputStream) {
        val utf8 = value.toByteArray(Charsets.UTF_8)
        val maxContent = max(0, length - 1)
        val copyLen = min(utf8.size, maxContent)
        out.write(utf8, 0, copyLen)
        repeat(length - copyLen) { out.write(0) }
    }

    internal fun parseFirmwareVersionScaled(version: String?): Int {
        if (version.isNullOrEmpty()) return 0xFFFF
        val parts = version.split('.')
        val major = parts.firstOrNull()
            ?.filter { it.isDigit() }
            ?.toIntOrNull()
            ?: return 0xFFFF
        val minor = if (parts.size >= 2) {
            parts[1].filter { it.isDigit() }.toIntOrNull() ?: 0
        } else {
            0
        }
        val scaled = major * 100 + minor.coerceIn(0, 99)
        return scaled.coerceIn(0, 0xFFFE)
    }

    private fun appendDefinition(
        local: Int,
        global: Int,
        fields: List<FieldDef>,
        out: ByteArrayOutputStream
    ) {
        out.write(0x40 or (local and 0x0F)) // Definition record header
        out.write(0x00)                      // reserved
        out.write(0x00)                      // architecture: 0 = little-endian
        appendUInt16LE(global, out)
        out.write(fields.size and 0xFF)
        for (field in fields) {
            out.write(field.num and 0xFF)
            out.write(field.size and 0xFF)
            out.write(field.baseType and 0xFF)
        }
    }

    private fun appendUInt16LE(value: Int, out: ByteArrayOutputStream) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    private fun appendInt16LE(value: Int, out: ByteArrayOutputStream) {
        appendUInt16LE(value and 0xFFFF, out)
    }

    private fun appendUInt32LE(value: Long, out: ByteArrayOutputStream) {
        out.write((value and 0xFFL).toInt())
        out.write(((value ushr 8) and 0xFFL).toInt())
        out.write(((value ushr 16) and 0xFFL).toInt())
        out.write(((value ushr 24) and 0xFFL).toInt())
    }

    private fun appendInt32LE(value: Int, out: ByteArrayOutputStream) {
        appendUInt32LE(value.toLong() and 0xFFFF_FFFFL, out)
    }
}
