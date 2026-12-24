package com.bayride.app.bluetooth

import java.util.UUID
import kotlin.math.sqrt

object HrmUuids {
    private fun baseUuid(short16Hex: String): UUID =
        UUID.fromString("0000$short16Hex-0000-1000-8000-00805f9b34fb")

    val HEART_RATE_SERVICE: UUID = baseUuid("180D")
    val HEART_RATE_MEASUREMENT: UUID = baseUuid("2A37")
    val BODY_SENSOR_LOCATION: UUID = baseUuid("2A38")
    val HEART_RATE_CONTROL_POINT: UUID = baseUuid("2A39")
}

object HrmProtocol {
    /**
     * Parses Bluetooth SIG Heart Rate Measurement (0x2A37).
     * Bit 0 == 0 => uint8 BPM; Bit 0 == 1 => uint16 LE BPM.
     * Valid range is 1..249 bpm.
     */
    fun parseHeartRateMeasurement(bytes: ByteArray): Int? =
        parseDetailedMeasurement(bytes)?.bpm

    /**
     * Parses full Bluetooth SIG Heart Rate Measurement (0x2A37) including sensor contact,
     * energy expended, and RR intervals (1/1024 s converted to milliseconds).
     */
    fun parseDetailedMeasurement(bytes: ByteArray): HrmMeasurement? {
        if (bytes.size < 2) return null
        val flags = bytes[0].toInt() and 0xFF
        val is16Bit = (flags and 0x01) != 0
        var offset = 1

        val bpm = if (is16Bit) {
            if (bytes.size < 3) return null
            val v = (bytes[1].toInt() and 0xFF) or ((bytes[2].toInt() and 0xFF) shl 8)
            offset += 2
            v
        } else {
            val v = bytes[1].toInt() and 0xFF
            offset += 1
            v
        }
        if (bpm !in 1..249) return null

        // Bits 1..2: Sensor Contact Status (bit 2 = supported, bit 1 = detected)
        val contactSupported = (flags and 0x04) != 0
        val contactDetected = contactSupported && ((flags and 0x02) != 0)

        // Bit 3: Energy Expended Present (uint16 LE, kJ)
        var energyExpendedKJ: Int? = null
        if ((flags and 0x08) != 0 && offset + 2 <= bytes.size) {
            energyExpendedKJ = (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8)
            offset += 2
        }

        // Bit 4: RR-Interval Present (one or more uint16 LE values in 1/1024 s)
        val rrIntervalsMS = mutableListOf<Double>()
        if ((flags and 0x10) != 0) {
            while (offset + 2 <= bytes.size) {
                val raw = (bytes[offset].toInt() and 0xFF) or
                    ((bytes[offset + 1].toInt() and 0xFF) shl 8)
                rrIntervalsMS.add(raw * 1000.0 / 1024.0)
                offset += 2
            }
        }

        return HrmMeasurement(
            bpm = bpm,
            sensorContactSupported = contactSupported,
            sensorContactDetected = contactDetected,
            energyExpendedKJ = energyExpendedKJ,
            rrIntervalsMS = rrIntervalsMS
        )
    }

    /** Parses Bluetooth SIG Body Sensor Location (0x2A38). */
    fun parseBodySensorLocation(bytes: ByteArray): HrBodySensorLocation? {
        val raw = bytes.firstOrNull()?.toInt()?.and(0xFF) ?: return null
        return HrBodySensorLocation.fromCode(raw)
    }

    /**
     * Computes RMSSD (Root Mean Square of Successive Differences) in milliseconds.
     * Requires at least 2 valid physiological RR intervals in 300.0..2000.0 ms.
     */
    fun computeRmssd(rrIntervalsMS: List<Double>): Double? {
        val valid = rrIntervalsMS.filter { it.isFinite() && it in 300.0..2000.0 }
        if (valid.size < 2) return null

        var sumSquaredDiffs = 0.0
        for (i in 1 until valid.size) {
            val diff = valid[i] - valid[i - 1]
            sumSquaredDiffs += diff * diff
        }
        return sqrt(sumSquaredDiffs / (valid.size - 1).toDouble())
    }
}
