package com.bayride.app.bluetooth.protocols

import com.bayride.app.bluetooth.FtmsProtocol
import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.pow
import kotlin.math.roundToInt

// MARK: - Cycling Speed and Cadence (CSC - 0x1816)

object CscUuids {
    val SERVICE: UUID = UUID.fromString("00001816-0000-1000-8000-00805f9b34fb")
    val MEASUREMENT: UUID = UUID.fromString("00002A5B-0000-1000-8000-00805f9b34fb")
    val FEATURE: UUID = UUID.fromString("00002A5C-0000-1000-8000-00805f9b34fb")
}

data class CscMeasurement(
    val hasWheelData: Boolean,
    val cumulativeWheelRevolutions: Long?,
    val lastWheelEventTime: Int?, // 1/1024 s resolution
    val hasCrankData: Boolean,
    val cumulativeCrankRevolutions: Int?,
    val lastCrankEventTime: Int? // 1/1024 s resolution
)

object CscProtocol {
    fun parseMeasurement(bytes: ByteArray): CscMeasurement? {
        if (bytes.isEmpty()) return null

        val flags = bytes[0].toInt() and 0xFF
        val hasWheel = (flags and 0x01) != 0
        val hasCrank = (flags and 0x02) != 0
        var offset = 1

        var wheelRevs: Long? = null
        var wheelTime: Int? = null
        if (hasWheel) {
            if (offset + 6 > bytes.size) return null
            wheelRevs = FtmsProtocol.readUInt32LE(bytes, offset)
            wheelTime = FtmsProtocol.readUInt16LE(bytes, offset + 4)
            offset += 6
        }

        var crankRevs: Int? = null
        var crankTime: Int? = null
        if (hasCrank) {
            if (offset + 4 > bytes.size) return null
            crankRevs = FtmsProtocol.readUInt16LE(bytes, offset)
            crankTime = FtmsProtocol.readUInt16LE(bytes, offset + 2)
        }

        return CscMeasurement(
            hasWheelData = hasWheel,
            cumulativeWheelRevolutions = wheelRevs,
            lastWheelEventTime = wheelTime,
            hasCrankData = hasCrank,
            cumulativeCrankRevolutions = crankRevs,
            lastCrankEventTime = crankTime
        )
    }
}

data class CscKinematicsResult(
    val speedKMH: Double?,
    val cadenceRPM: Double?
)

/**
 * Computes instantaneous speed and cadence from cumulative CSC wheel (uint32) and
 * crank (uint16) revolutions with 1/1024 s event time wraparound handling and idle timeout.
 */
class CscKinematicsTracker(
    var wheelCircumferenceMM: Int = 2105,
    val idleTimeoutSeconds: Double = 4.0
) {
    private var lastWheelRevs: Long? = null
    private var lastWheelTime: Int? = null
    private var lastWheelChangeMillis: Long? = null
    private var lastSpeedKMH: Double? = null

    private var lastCrankRevs: Int? = null
    private var lastCrankTime: Int? = null
    private var lastCrankChangeMillis: Long? = null
    private var lastCadenceRPM: Double? = null

    fun update(
        measurement: CscMeasurement,
        timestampMillis: Long = System.currentTimeMillis()
    ): CscKinematicsResult {
        var speedOut: Double? = null
        if (measurement.hasWheelData &&
            measurement.cumulativeWheelRevolutions != null &&
            measurement.lastWheelEventTime != null
        ) {
            val revs = measurement.cumulativeWheelRevolutions
            val eventTime = measurement.lastWheelEventTime
            val prevRevs = lastWheelRevs
            val prevTime = lastWheelTime
            if (prevRevs != null && prevTime != null) {
                val revDelta = (revs - prevRevs) and 0xFFFF_FFFFL
                val timeDelta = (eventTime - prevTime) and 0xFFFF
                if (revDelta > 0L && timeDelta > 0) {
                    val dt = timeDelta / 1024.0
                    val distanceMeters = revDelta.toDouble() * (wheelCircumferenceMM / 1000.0)
                    val kmh = (distanceMeters / dt) * 3.6
                    if (kmh.isFinite() && kmh >= 0.0 && kmh < 150.0) {
                        lastSpeedKMH = kmh
                        speedOut = kmh
                    }
                    lastWheelChangeMillis = timestampMillis
                } else {
                    val changed = lastWheelChangeMillis
                    if (changed != null && (timestampMillis - changed) / 1000.0 >= idleTimeoutSeconds) {
                        lastSpeedKMH = 0.0
                        speedOut = 0.0
                    } else {
                        speedOut = lastSpeedKMH
                    }
                }
            } else {
                lastWheelChangeMillis = timestampMillis
            }
            lastWheelRevs = revs
            lastWheelTime = eventTime
        }

        var cadenceOut: Double? = null
        if (measurement.hasCrankData &&
            measurement.cumulativeCrankRevolutions != null &&
            measurement.lastCrankEventTime != null
        ) {
            val revs = measurement.cumulativeCrankRevolutions
            val eventTime = measurement.lastCrankEventTime
            val prevRevs = lastCrankRevs
            val prevTime = lastCrankTime
            if (prevRevs != null && prevTime != null) {
                val revDelta = (revs - prevRevs) and 0xFFFF
                val timeDelta = (eventTime - prevTime) and 0xFFFF
                if (revDelta > 0 && timeDelta > 0) {
                    val dt = timeDelta / 1024.0
                    val rpm = (revDelta.toDouble() / dt) * 60.0
                    if (rpm.isFinite() && rpm >= 0.0 && rpm < 250.0) {
                        lastCadenceRPM = rpm
                        cadenceOut = rpm
                    }
                    lastCrankChangeMillis = timestampMillis
                } else {
                    val changed = lastCrankChangeMillis
                    if (changed != null && (timestampMillis - changed) / 1000.0 >= idleTimeoutSeconds) {
                        lastCadenceRPM = 0.0
                        cadenceOut = 0.0
                    } else {
                        cadenceOut = lastCadenceRPM
                    }
                }
            } else {
                lastCrankChangeMillis = timestampMillis
            }
            lastCrankRevs = revs
            lastCrankTime = eventTime
        }

        return CscKinematicsResult(speedKMH = speedOut, cadenceRPM = cadenceOut)
    }

    fun reset() {
        lastWheelRevs = null
        lastWheelTime = null
        lastWheelChangeMillis = null
        lastSpeedKMH = null

        lastCrankRevs = null
        lastCrankTime = null
        lastCrankChangeMillis = null
        lastCadenceRPM = null
    }
}

// MARK: - Virtual Power Curves (Classic Fluid/Magnetic Trainers & Rollers)

@Serializable
data class VirtualPowerCurve(
    val id: String,
    val name: String,
    val brand: String,
    val description: String,
    val c0: Double,
    val c1: Double,
    val c2: Double,
    val c3: Double
) {
    fun watts(forSpeedKMH: Double): Int {
        if (!forSpeedKMH.isFinite() || forSpeedKMH <= 0.1) return 0
        val p = c0 + c1 * forSpeedKMH + c2 * forSpeedKMH * forSpeedKMH + c3 * forSpeedKMH * forSpeedKMH * forSpeedKMH
        return p.roundToInt().coerceIn(0, 2000)
    }
}

object VirtualPowerLibrary {
    val allCurves: List<VirtualPowerCurve> = listOf(
        VirtualPowerCurve(
            id = "kurt_kinetic_road_machine",
            name = "Road Machine",
            brand = "Kurt Kinetic",
            description = "Classic progressive fluid resistance curve (~222 W at 30 km/h).",
            c0 = 0.0, c1 = 3.259, c2 = 0.0, c3 = 0.00460
        ),
        VirtualPowerCurve(
            id = "saris_fluid2",
            name = "Fluid2",
            brand = "Saris",
            description = "Popular progressive fluid unit (~213 W at 30 km/h).",
            c0 = 0.0, c1 = 2.800, c2 = 0.020, c3 = 0.00410
        ),
        VirtualPowerCurve(
            id = "tacx_blue_motion",
            name = "Blue Motion",
            brand = "Tacx",
            description = "Magnetic trainer at mid-resistance setting (~215 W at 30 km/h).",
            c0 = 0.0, c1 = 5.800, c2 = 0.045, c3 = 0.0
        ),
        VirtualPowerCurve(
            id = "generic_fluid",
            name = "Generic Fluid Trainer",
            brand = "Generic",
            description = "Balanced cubic fluid curve (~220 W at 30 km/h).",
            c0 = 0.0, c1 = 3.100, c2 = 0.015, c3 = 0.00420
        ),
        VirtualPowerCurve(
            id = "generic_magnetic",
            name = "Generic Magnetic Trainer",
            brand = "Generic",
            description = "Progressive magnetic resistance curve (~201 W at 30 km/h).",
            c0 = 0.0, c1 = 5.200, c2 = 0.050, c3 = 0.0
        ),
        VirtualPowerCurve(
            id = "indoor_rollers",
            name = "Indoor Rollers",
            brand = "Generic",
            description = "Low-inertia roller resistance curve (~189 W at 30 km/h).",
            c0 = 0.0, c1 = 4.500, c2 = 0.060, c3 = 0.0
        ),
        VirtualPowerCurve(
            id = "kurt_kinetic_rock_and_roll",
            name = "Rock and Roll Fluid",
            brand = "Kurt Kinetic",
            description = "Fluid unit on rocking frame (~226 W at 30 km/h).",
            c0 = 0.0, c1 = 3.350, c2 = 0.0, c3 = 0.00465
        ),
        VirtualPowerCurve(
            id = "saris_magneto",
            name = "Magneto",
            brand = "Saris",
            description = "Progressive magnetic trainer (~205 W at 30 km/h).",
            c0 = 0.0, c1 = 3.600, c2 = 0.048, c3 = 0.00200
        ),
        VirtualPowerCurve(
            id = "tacx_boost",
            name = "Boost (Pos 5)",
            brand = "Garmin Tacx",
            description = "Magnetic trainer at resistance position 5 (~240 W at 30 km/h).",
            c0 = 0.0, c1 = 6.200, c2 = 0.060, c3 = 0.0
        ),
        VirtualPowerCurve(
            id = "tacx_blue_matic",
            name = "Blue Matic (Pos 5)",
            brand = "Garmin Tacx",
            description = "Magnetic trainer at resistance position 5 (~198 W at 30 km/h).",
            c0 = 0.0, c1 = 5.100, c2 = 0.050, c3 = 0.0
        ),
        VirtualPowerCurve(
            id = "elite_qubo_fluid",
            name = "Qubo Fluid",
            brand = "Elite",
            description = "Progressive fluid resistance unit (~233 W at 30 km/h).",
            c0 = 0.0, c1 = 2.950, c2 = 0.025, c3 = 0.00450
        ),
        VirtualPowerCurve(
            id = "elite_novo_force",
            name = "Novo Force (Pos 4)",
            brand = "Elite",
            description = "Magnetic trainer at resistance position 4 (~190 W at 30 km/h).",
            c0 = 0.0, c1 = 4.900, c2 = 0.048, c3 = 0.0
        )
    )

    fun curve(id: String): VirtualPowerCurve =
        allCurves.firstOrNull { it.id == id }
            ?: allCurves.firstOrNull { it.id == "generic_fluid" }
            ?: allCurves.first()

    fun watts(forSpeedKMH: Double, curveId: String): Int =
        curve(curveId).watts(forSpeedKMH)
}

// MARK: - Concept2 PM5 (BikeErg / RowErg / SkiErg)

object Concept2Pm5Uuids {
    val SERVICE: UUID = UUID.fromString("CE060000-43E5-11E4-916C-0800200C9A66")
    val GENERAL_STATUS: UUID = UUID.fromString("CE060031-43E5-11E4-916C-0800200C9A66")
    val ADDITIONAL_STATUS: UUID = UUID.fromString("CE060032-43E5-11E4-916C-0800200C9A66")
}

data class Concept2GeneralStatus(
    val elapsedTimeSeconds: Double,
    val distanceMeters: Double
)

data class Concept2AdditionalStatus(
    val cadenceRPM: Double,
    val paceSecondsPer500m: Double,
    val powerWatts: Int,
    val heartRateBPM: Int?
)

object Concept2Pm5Protocol {
    /** Parses PM5 General Status (CE060031): bytes 0..2 elapsed (0.01 s), bytes 3..5 distance (0.1 m). */
    fun parseGeneralStatus(bytes: ByteArray): Concept2GeneralStatus? {
        if (bytes.size < 6) return null
        val elapsedRaw = (bytes[0].toInt() and 0xFF) or
            ((bytes[1].toInt() and 0xFF) shl 8) or
            ((bytes[2].toInt() and 0xFF) shl 16)
        val distanceRaw = (bytes[3].toInt() and 0xFF) or
            ((bytes[4].toInt() and 0xFF) shl 8) or
            ((bytes[5].toInt() and 0xFF) shl 16)
        return Concept2GeneralStatus(
            elapsedTimeSeconds = elapsedRaw * 0.01,
            distanceMeters = distanceRaw * 0.1
        )
    }

    /**
     * Parses PM5 Additional Status 1 (CE060032):
     * bytes 0..2 elapsed (0.01 s), bytes 3..4 speed (0.001 m/s), byte 5 stroke/cadence (rpm),
     * byte 6 heart rate (255 = invalid), bytes 7..8 current pace (0.01 s / 500m).
     * Power is computed via the official Concept2 formula: P = 2.80 / (pace / 500)^3.
     */
    fun parseAdditionalStatus(bytes: ByteArray): Concept2AdditionalStatus? {
        if (bytes.size < 9) return null
        val speedMPS = FtmsProtocol.readUInt16LE(bytes, 3) * 0.001
        val cadence = (bytes[5].toInt() and 0xFF).toDouble()
        val hrRaw = bytes[6].toInt() and 0xFF
        val hr = if (hrRaw in 1..249) hrRaw else null
        val paceSec = FtmsProtocol.readUInt16LE(bytes, 7) * 0.01

        val watts = when {
            paceSec > 0.0 -> {
                val speedFromPace = 500.0 / paceSec
                (2.80 * speedFromPace * speedFromPace * speedFromPace).roundToInt().coerceIn(0, 2500)
            }
            speedMPS > 0.0 -> {
                (2.80 * speedMPS * speedMPS * speedMPS).roundToInt().coerceIn(0, 2500)
            }
            else -> 0
        }

        return Concept2AdditionalStatus(
            cadenceRPM = cadence,
            paceSecondsPer500m = paceSec,
            powerWatts = watts,
            heartRateBPM = hr
        )
    }
}

// MARK: - Keiser M3i Passive Manufacturer Data Broadcast

data class KeiserM3iBroadcast(
    val cadenceRPM: Double,
    val heartRateBPM: Int?,
    val powerWatts: Int,
    val calories: Int,
    val gear: Int?,
    val buildMajor: Int,
    val buildMinor: Int
)

object KeiserM3iProtocol {
    const val MANUFACTURER_COMPANY_ID: Int = 0x0102

    /**
     * Parses Keiser M3i BLE manufacturer advertisement data.
     * Accepts payloads both with and without the 2-byte LE company ID prefix (0x02, 0x01).
     */
    fun parseManufacturerData(bytes: ByteArray): KeiserM3iBroadcast? {
        if (bytes.size < 12) return null

        val offset = if (bytes.size >= 14 && FtmsProtocol.readUInt16LE(bytes, 0) == MANUFACTURER_COMPANY_ID) {
            2
        } else {
            0
        }
        if (bytes.size < offset + 12) return null

        val buildMajor = bytes[offset].toInt() and 0xFF
        val buildMinor = bytes[offset + 1].toInt() and 0xFF
        val cadenceRaw = FtmsProtocol.readUInt16LE(bytes, offset + 4)
        val hrRaw = FtmsProtocol.readUInt16LE(bytes, offset + 6)
        val power = FtmsProtocol.readUInt16LE(bytes, offset + 8)
        val calories = FtmsProtocol.readUInt16LE(bytes, offset + 10)
        val hr = if (hrRaw in 1..2499) (hrRaw / 10.0).roundToInt() else null

        val gear = if (bytes.size > offset + 16 && (bytes[offset + 16].toInt() and 0xFF) > 0) {
            bytes[offset + 16].toInt() and 0xFF
        } else {
            null
        }

        return KeiserM3iBroadcast(
            cadenceRPM = cadenceRaw * 0.1,
            heartRateBPM = hr,
            powerWatts = power,
            calories = calories,
            gear = gear,
            buildMajor = buildMajor,
            buildMinor = buildMinor
        )
    }
}

// MARK: - Elite Sterzo Smart Steering

object SterzoUuids {
    val SERVICE: UUID = UUID.fromString("347B0001-7635-408B-8918-8FF3949CE592")
    val STEERING_ANGLE: UUID = UUID.fromString("347B0030-7635-408B-8918-8FF3949CE592")
    val CONTROL_POINT: UUID = UUID.fromString("347B0031-7635-408B-8918-8FF3949CE592")
    val CHALLENGE: UUID = UUID.fromString("347B0032-7635-408B-8918-8FF3949CE592")
}

object SterzoProtocol {
    /** Parses Float32 LE steering angle in degrees, clamped to -45.0..45.0. */
    fun parseSteeringAngle(bytes: ByteArray): Double? {
        if (bytes.size < 4) return null
        val bits = FtmsProtocol.readUInt32LE(bytes, 0).toInt()
        val angle = Float.fromBits(bits).toDouble()
        if (!angle.isFinite()) return null
        return angle.coerceIn(-45.0, 45.0)
    }

    fun activationChallengeResponse(): ByteArray = byteArrayOf(0x03, 0x10)
}

// MARK: - Zwift Play / Click / Ride Controller

object ZwiftControllerUuids {
    val SERVICE: UUID = UUID.fromString("00000001-19CA-4651-86E5-FA29DCDD09D1")
    val ASYNC_CHAR: UUID = UUID.fromString("00000002-19CA-4651-86E5-FA29DCDD09D1")
    val SYNC_RX: UUID = UUID.fromString("00000003-19CA-4651-86E5-FA29DCDD09D1")
    val SYNC_TX: UUID = UUID.fromString("00000004-19CA-4651-86E5-FA29DCDD09D1")
}

sealed class ZwiftControllerEvent {
    data object ShiftUp : ZwiftControllerEvent()
    data object ShiftDown : ZwiftControllerEvent()
    data object SteerLeft : ZwiftControllerEvent()
    data object SteerRight : ZwiftControllerEvent()
    data class ButtonPress(val code: Int) : ZwiftControllerEvent()
    data class Unknown(val payload: ByteArray) : ZwiftControllerEvent() {
        override fun equals(other: Any?): Boolean =
            this === other || (other is Unknown && payload.contentEquals(other.payload))

        override fun hashCode(): Int = payload.contentHashCode()
    }
}

object ZwiftControllerProtocol {
    fun handshake(): ByteArray = "RideOn".toByteArray(Charsets.UTF_8)

    fun parseEvent(bytes: ByteArray): ZwiftControllerEvent {
        if (bytes.isEmpty()) return ZwiftControllerEvent.Unknown(bytes)

        val b0 = bytes[0].toInt() and 0xFF
        val code: Int = when {
            bytes.size >= 2 && (b0 == 0x23 || b0 == 0x07) -> bytes[1].toInt() and 0xFF
            bytes.size == 1 -> b0
            else -> return ZwiftControllerEvent.Unknown(bytes)
        }

        return when (code) {
            0x01 -> ZwiftControllerEvent.ShiftUp
            0x02 -> ZwiftControllerEvent.ShiftDown
            0x03 -> ZwiftControllerEvent.SteerLeft
            0x04 -> ZwiftControllerEvent.SteerRight
            else -> if (bytes.size >= 2) {
                ZwiftControllerEvent.ButtonPress(code)
            } else {
                ZwiftControllerEvent.Unknown(bytes)
            }
        }
    }
}

// MARK: - CORE Body Temperature Sensor (Health Thermometer 0x1809)

object CoreTempUuids {
    val HEALTH_THERMOMETER_SERVICE: UUID = UUID.fromString("00001809-0000-1000-8000-00805f9b34fb")
    val TEMPERATURE_MEASUREMENT: UUID = UUID.fromString("00002A1C-0000-1000-8000-00805f9b34fb")
    val CORE_VENDOR_SERVICE: UUID = UUID.fromString("00002100-5B1E-4347-B07C-97B514DAE121")
}

object CoreTempProtocol {
    /**
     * Parses IEEE-11073 32-bit FLOAT LE temperature measurement (0x2A1C) with flags byte.
     * Converts Fahrenheit to Celsius if bit 0 is set and validates physiological range 30..45 C.
     */
    fun parseTemperatureCelsius(bytes: ByteArray): Double? {
        if (bytes.size < 5) return null

        val isFahrenheit = ((bytes[0].toInt() and 0xFF) and 0x01) != 0
        val raw = FtmsProtocol.readUInt32LE(bytes, 1).toInt()
        val unsignedMantissa = raw and 0x00FF_FFFF
        // Reject IEEE-11073 special values: NaN, NRes, +INF, -INF, RFU
        when (unsignedMantissa) {
            0x007F_FFFF, 0x0080_0000, 0x007F_FFFE, 0x0080_0002, 0x0080_0001 -> return null
        }

        val mantissa = if ((unsignedMantissa and 0x0080_0000) != 0) {
            unsignedMantissa or 0xFF00_0000.toInt()
        } else {
            unsignedMantissa
        }
        val exponent = bytes[4].toInt() // signed byte -128..127
        var temp = mantissa.toDouble() * 10.0.pow(exponent.toDouble())
        if (isFahrenheit) {
            temp = (temp - 32.0) * 5.0 / 9.0
        }

        if (!temp.isFinite() || temp < 30.0 || temp > 45.0) return null
        return temp
    }
}

// MARK: - Standard BLE Helpers (Battery / Device Information Service)

object BleStandardHelpers {
    fun parseBatteryLevel(bytes: ByteArray): Int? {
        val raw = bytes.firstOrNull()?.toInt()?.and(0xFF) ?: return null
        return if (raw <= 100) raw else null
    }

    fun parseUtf8String(bytes: ByteArray): String? {
        val end = bytes.indexOfFirst { it == 0.toByte() }.let { if (it < 0) bytes.size else it }
        if (end <= 0) return null
        val text = String(bytes, 0, end, Charsets.UTF_8).trim()
        return text.ifEmpty { null }
    }
}
