package com.bayride.app.bluetooth.protocols

import java.util.UUID
import kotlin.math.roundToInt

object WahooLegacyUuids {
    val TRAINER_CONTROL: UUID = UUID.fromString("A026E005-0A7D-4AB3-97FA-F1500F9FEB8B")
    val HEADWIND_SERVICE: UUID = UUID.fromString("A026EE0C-0A7D-4AB3-97FA-F1500F9FEB8B")
    val HEADWIND_CHARACTERISTIC: UUID = UUID.fromString("A026E038-0A7D-4AB3-97FA-F1500F9FEB8B")
}

data class WahooLegacyResponse(
    val status: Int,
    val opCode: Int
) {
    val isSuccess: Boolean get() = status == 0x01
}

object WahooLegacyProtocol {
    /** Unlocks legacy Wahoo trainer control point. */
    fun unlock(): ByteArray = byteArrayOf(0x20, 0xEE.toByte(), 0xFC.toByte())

    /** Op Code 0x42: Set ERG mode target power (uint16 LE watts). */
    fun setErgMode(watts: Int): ByteArray {
        val clamped = watts.coerceIn(0, 2500)
        return byteArrayOf(
            0x42,
            (clamped and 0xFF).toByte(),
            ((clamped ushr 8) and 0xFF).toByte()
        )
    }

    /** Op Code 0x43: Set SIM mode parameters (weight * 100, crr * 10000, cw * 1000). */
    fun setSimMode(weightKg: Double, crr: Double, cw: Double): ByteArray {
        val w = (weightKg * 100.0).roundToInt().coerceIn(0, 65_535)
        val r = (crr * 10_000.0).roundToInt().coerceIn(0, 65_535)
        val c = (cw * 1000.0).roundToInt().coerceIn(0, 65_535)
        return byteArrayOf(
            0x43,
            (w and 0xFF).toByte(), ((w ushr 8) and 0xFF).toByte(),
            (r and 0xFF).toByte(), ((r ushr 8) and 0xFF).toByte(),
            (c and 0xFF).toByte(), ((c ushr 8) and 0xFF).toByte()
        )
    }

    /** Op Code 0x46: Set grade ((clamp(-1, 1, gradePercent / 100) + 1) * 32768). */
    fun setGrade(gradePercent: Double): ByteArray {
        val normalized = (gradePercent / 100.0).coerceIn(-1.0, 1.0)
        val scaled = ((normalized + 1.0) * 32_768.0).roundToInt().coerceIn(0, 65_535)
        return byteArrayOf(
            0x46,
            (scaled and 0xFF).toByte(),
            ((scaled ushr 8) and 0xFF).toByte()
        )
    }

    /** Op Code 0x40: Set resistance level (clamp(0, 1, percent / 100) * 16383). */
    fun setResistance(percent: Double): ByteArray {
        val normalized = (percent / 100.0).coerceIn(0.0, 1.0)
        val scaled = (normalized * 16_383.0).roundToInt().coerceIn(0, 16_383)
        return byteArrayOf(
            0x40,
            (scaled and 0xFF).toByte(),
            ((scaled ushr 8) and 0xFF).toByte()
        )
    }

    /** Op Code 0x48: Set wheel circumference in mm (uint16 LE). */
    fun setWheelCircumference(mm: Int): ByteArray {
        val clamped = mm.coerceIn(0, 65_535)
        return byteArrayOf(
            0x48,
            (clamped and 0xFF).toByte(),
            ((clamped ushr 8) and 0xFF).toByte()
        )
    }

    fun parseResponse(bytes: ByteArray): WahooLegacyResponse? {
        if (bytes.size < 2) return null
        return WahooLegacyResponse(
            status = bytes[0].toInt() and 0xFF,
            opCode = bytes[1].toInt() and 0xFF
        )
    }
}

data class HeadwindState(
    val speedPercent: Int,
    val modeCode: Int
)

object WahooHeadwindProtocol {
    fun setOff(): ByteArray = byteArrayOf(0x02, 0x00)

    fun setManualSpeed(percent: Int): ByteArray {
        val clamped = percent.coerceIn(0, 100)
        return byteArrayOf(0x02, clamped.toByte())
    }

    fun setHeartRateMode(): ByteArray = byteArrayOf(0x04, 0x02)

    fun setSpeedMode(): ByteArray = byteArrayOf(0x04, 0x03)

    /**
     * Parses Wahoo Headwind status notifications (supports 4-byte [0xFD, ?, speed, mode],
     * 3-byte [header, speed, mode], or 2-byte [speed, mode]).
     */
    fun parseState(bytes: ByteArray): HeadwindState? = when {
        bytes.size >= 4 && (bytes[0].toInt() and 0xFF) == 0xFD -> HeadwindState(
            speedPercent = (bytes[2].toInt() and 0xFF).coerceIn(0, 100),
            modeCode = bytes[3].toInt() and 0xFF
        )
        bytes.size >= 3 -> HeadwindState(
            speedPercent = (bytes[1].toInt() and 0xFF).coerceIn(0, 100),
            modeCode = bytes[2].toInt() and 0xFF
        )
        bytes.size == 2 -> HeadwindState(
            speedPercent = (bytes[0].toInt() and 0xFF).coerceIn(0, 100),
            modeCode = bytes[1].toInt() and 0xFF
        )
        else -> null
    }

    /**
     * Computes recommended fan speed percentage (0..100) for modes:
     * `"off"`, `"manual"`, `"heartRate"`, `"speed"`.
     */
    fun recommendedFanPercent(
        heartRateBPM: Int?,
        maxHR: Int,
        speedKMH: Double,
        mode: String
    ): Int = when (mode) {
        "off" -> 0
        "manual" -> 50
        "heartRate" -> {
            if (heartRateBPM == null || maxHR <= 0) {
                0
            } else {
                val low = maxHR * 0.50
                val high = maxHR * 0.90
                if (high <= low) {
                    0
                } else {
                    val ratio = ((heartRateBPM - low) / (high - low)).coerceIn(0.0, 1.0)
                    (ratio * 100.0).roundToInt()
                }
            }
        }
        "speed" -> {
            val clamped = speedKMH.coerceIn(0.0, 45.0)
            ((clamped / 45.0) * 100.0).roundToInt()
        }
        else -> 0
    }
}
