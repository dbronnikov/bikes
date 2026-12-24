package com.bayride.app.bluetooth.protocols

import java.util.UUID
import kotlin.math.pow
import kotlin.math.roundToInt

// MARK: - Echelon Proprietary BLE

object EchelonUuids {
    val SERVICE: UUID = UUID.fromString("0BF669F0-45F2-11E7-9598-0800200C9A66")
    val WRITE_CHAR: UUID = UUID.fromString("0BF669F2-45F2-11E7-9598-0800200C9A66")
    val NOTIFY_CHAR: UUID = UUID.fromString("0BF669F4-45F2-11E7-9598-0800200C9A66")
}

data class EchelonTelemetry(
    val resistanceLevel: Int,
    val cadenceRPM: Double,
    val estimatedPowerWatts: Int
)

object EchelonProtocol {
    /** Standard initialization handshake packets for Echelon Connect bikes. */
    fun handshakePackets(): List<ByteArray> = listOf(
        byteArrayOf(0xF0.toByte(), 0xB0.toByte(), 0x01, 0x01, 0xA2.toByte()),
        byteArrayOf(0xF0.toByte(), 0xA0.toByte(), 0x01, 0x01, 0x92.toByte())
    )

    /** Parses Echelon resistance (`0xD2`) and sensor telemetry (`0xD1`) packets. */
    fun parseSensorPacket(bytes: ByteArray): EchelonTelemetry? {
        if (bytes.size < 5 || (bytes[0].toInt() and 0xFF) != 0xF0) return null

        return when (bytes[1].toInt() and 0xFF) {
            0xD2 -> {
                val resistance = (bytes[3].toInt() and 0xFF).coerceIn(1, 32)
                EchelonTelemetry(
                    resistanceLevel = resistance,
                    cadenceRPM = 0.0,
                    estimatedPowerWatts = 0
                )
            }

            0xD1 -> {
                if (bytes.size < 12) return null
                val cadenceRaw = ((bytes[9].toInt() and 0xFF) shl 8) or (bytes[10].toInt() and 0xFF)
                val cadence = cadenceRaw.toDouble()
                if (cadence < 0.0 || cadence > 250.0) return null
                val resistance = (bytes[11].toInt() and 0xFF).coerceIn(1, 32)
                val power = estimatePowerWatts(resistance = resistance, cadenceRPM = cadence)
                EchelonTelemetry(
                    resistanceLevel = resistance,
                    cadenceRPM = cadence,
                    estimatedPowerWatts = power
                )
            }

            else -> null
        }
    }

    /**
     * Estimates power in watts from Echelon resistance (1..32) and cadence (RPM).
     * Monotonically increasing in both resistance and cadence; returns 0 when cadence <= 0.
     */
    fun estimatePowerWatts(resistance: Int, cadenceRPM: Double): Int {
        if (!cadenceRPM.isFinite() || cadenceRPM <= 0.0) return 0
        val r = resistance.coerceIn(1, 32).toDouble()
        val resistanceFactor = 0.7 + 0.14 * r + 0.018 * r * r
        val watts = 15.0 * resistanceFactor * (cadenceRPM / 60.0).pow(1.5)
        return watts.roundToInt().coerceIn(0, 2000)
    }
}

// MARK: - Electronic Shifting (Shimano Di2 / SRAM eTap AXS / Campagnolo EPS)

object ElectronicShiftingUuids {
    val SHIMANO_DI2_SERVICE: UUID = UUID.fromString("000018EF-5348-494D-414E-4F5F424C4500")
    val SHIMANO_GEAR_CHAR: UUID = UUID.fromString("00002AC2-5348-494D-414E-4F5F424C4500")
    val SRAM_AXS_SERVICE: UUID = UUID.fromString("D973F2E0-B19E-11E2-9E96-0800200C9A66")
    val SRAM_AXS_DATA_CHAR: UUID = UUID.fromString("D973F2E1-B19E-11E2-9E96-0800200C9A66")
}

data class ElectronicGearState(
    val frontGear: Int,
    val rearGear: Int,
    val batteryPercent: Int? = null
) {
    val gearLabel: String get() = "$frontGear-$rearGear"
}

object ElectronicShiftingProtocol {
    /** Parses Shimano Di2 gear notification: `[frontGear, rearGear, optionalBatteryPercent]`. */
    fun parseShimanoDi2(bytes: ByteArray): ElectronicGearState? = parseGearPayload(bytes)

    /** Parses SRAM eTap AXS gear notification: `[frontGear, rearGear, optionalBatteryPercent]`. */
    fun parseSramAxs(bytes: ByteArray): ElectronicGearState? = parseGearPayload(bytes)

    /** Parses Campagnolo EPS gear notification: `[frontGear, rearGear, optionalBatteryPercent]`. */
    fun parseCampagnoloEps(bytes: ByteArray): ElectronicGearState? = parseGearPayload(bytes)

    private fun parseGearPayload(bytes: ByteArray): ElectronicGearState? {
        if (bytes.size < 2) return null
        val front = bytes[0].toInt() and 0xFF
        val rear = bytes[1].toInt() and 0xFF
        if (front !in 1..3 || rear !in 1..13) return null
        val battery = if (bytes.size >= 3 && (bytes[2].toInt() and 0xFF) <= 100) {
            bytes[2].toInt() and 0xFF
        } else {
            null
        }
        return ElectronicGearState(
            frontGear = front,
            rearGear = rear,
            batteryPercent = battery
        )
    }
}

// MARK: - Cycling Rearview Radar (Garmin Varia / Wahoo TRACKR / Bryton Gardia / Magene L508)

object CyclingRadarUuids {
    val SERVICE: UUID = UUID.fromString("6A4E3200-667B-11E3-949A-0800200C9A66")
    val MEASUREMENT: UUID = UUID.fromString("6A4E3203-667B-11E3-949A-0800200C9A66")
}

enum class RadarThreatLevel(val code: Int) {
    NONE(0),
    APPROACHING(1),
    FAST_APPROACHING(2);

    companion object {
        fun fromCode(code: Int): RadarThreatLevel =
            entries.firstOrNull { it.code == code } ?: NONE
    }
}

data class RadarTarget(
    val id: Int,
    val threatLevel: RadarThreatLevel,
    val distanceMeters: Int,
    val speedKMH: Int
)

data class RadarFrame(
    val targets: List<RadarTarget>
) {
    val highestThreat: RadarThreatLevel
        get() = targets.maxByOrNull { it.threatLevel.code }?.threatLevel ?: RadarThreatLevel.NONE

    val nearestMeters: Int?
        get() = targets.minOfOrNull { it.distanceMeters }
}

object CyclingRadarProtocol {
    /**
     * Parses a radar measurement packet consisting of a 1-byte header followed by
     * 3-byte target tuples `[idAndThreat, distanceMeters, speedKMH]`.
     * Upper 2 bits of `idAndThreat` encode [RadarThreatLevel]; lower 6 bits encode target ID.
     * Returns `null` for empty data and ignores truncated trailing bytes.
     */
    fun parsePacket(bytes: ByteArray): RadarFrame? {
        if (bytes.isEmpty()) return null

        val targets = mutableListOf<RadarTarget>()
        var offset = 1
        while (offset + 3 <= bytes.size) {
            val idAndThreat = bytes[offset].toInt() and 0xFF
            val threatRaw = (idAndThreat ushr 6) and 0x03
            val id = idAndThreat and 0x3F
            val threat = RadarThreatLevel.fromCode(threatRaw)
            val distanceMeters = bytes[offset + 1].toInt() and 0xFF
            val speedKMH = bytes[offset + 2].toInt() and 0xFF
            targets.add(
                RadarTarget(
                    id = id,
                    threatLevel = threat,
                    distanceMeters = distanceMeters,
                    speedKMH = speedKMH
                )
            )
            offset += 3
        }

        return RadarFrame(targets = targets)
    }
}

// MARK: - Muscle Oxygen (Moxy SmO2 / Train.Red)

object MuscleOxygenUuids {
    val MOXY_SERVICE: UUID = UUID.fromString("6404D801-4CB9-11E8-9C2D-FA7AE01BBEBC")
    val MOXY_DATA_CHAR: UUID = UUID.fromString("6404D804-4CB9-11E8-9C2D-FA7AE01BBEBC")
}

data class MuscleOxygenMeasurement(
    val smo2Percent: Double,
    val totalHemoglobinGDl: Double? = null
)

object MuscleOxygenProtocol {
    /**
     * Parses a Moxy SmO2 packet:
     * bytes 0..1: uint16 LE SmO2 in 0.1% (valid 0..100%, 0xFFFF = invalid)
     * bytes 2..3 (optional): uint16 LE tHb in 0.01 g/dL (valid 0..30 g/dL, 0xFFFF = invalid)
     */
    fun parseMoxyPacket(bytes: ByteArray): MuscleOxygenMeasurement? {
        if (bytes.size < 2) return null

        val smo2Raw = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
        if (smo2Raw == 0xFFFF) return null
        val smo2 = smo2Raw * 0.1
        if (smo2 < 0.0 || smo2 > 100.0) return null

        var thb: Double? = null
        if (bytes.size >= 4) {
            val thbRaw = (bytes[2].toInt() and 0xFF) or ((bytes[3].toInt() and 0xFF) shl 8)
            if (thbRaw != 0xFFFF) {
                val candidate = thbRaw * 0.01
                if (candidate in 0.0..30.0) {
                    thb = candidate
                }
            }
        }

        return MuscleOxygenMeasurement(
            smo2Percent = smo2,
            totalHemoglobinGDl = thb
        )
    }
}

// MARK: - Tire Pressure Monitoring (Quarq/SRAM TyreWiz / Zipp AXS)

object TirePressureUuids {
    val SERVICE: UUID = UUID.fromString("D973F2E0-B19E-11E2-9E96-0800200C9A66")
}

data class TirePressureReading(
    val psi: Double,
    val isFront: Boolean? = null
) {
    val bar: Double get() = psi * 0.0689476
}

object TirePressureProtocol {
    /**
     * Parses a tire pressure reading:
     * bytes 0..1: uint16 LE pressure in 0.1 PSI (validated 5..200 PSI)
     * byte 2 (optional): 0 = rear, 1 = front
     */
    fun parsePacket(bytes: ByteArray): TirePressureReading? {
        if (bytes.size < 2) return null

        val rawPSI = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
        val psi = rawPSI * 0.1
        if (psi < 5.0 || psi > 200.0) return null

        val isFront: Boolean? = if (bytes.size >= 3) {
            when (bytes[2].toInt() and 0xFF) {
                0 -> false
                1 -> true
                else -> null
            }
        } else {
            null
        }

        return TirePressureReading(psi = psi, isFront = isFront)
    }
}
