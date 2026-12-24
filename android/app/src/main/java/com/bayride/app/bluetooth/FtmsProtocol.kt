package com.bayride.app.bluetooth

import com.bayride.app.model.CpsMeasurement
import com.bayride.app.model.FtmsControlResponse
import com.bayride.app.model.FtmsIndoorBikeData
import com.bayride.app.model.SurfaceType
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object FtmsUuids {
    private fun baseUuid(short16Hex: String): UUID =
        UUID.fromString("0000$short16Hex-0000-1000-8000-00805f9b34fb")

    // Fitness Machine Service (FTMS)
    val FTMS_SERVICE: UUID = baseUuid("1826")
    val FITNESS_MACHINE_FEATURE: UUID = baseUuid("2ACC")
    val INDOOR_BIKE_DATA: UUID = baseUuid("2AD2")
    val TRAINING_STATUS: UUID = baseUuid("2AD3")
    val SUPPORTED_INCLINATION_RANGE: UUID = baseUuid("2AD5")
    val SUPPORTED_RESISTANCE_RANGE: UUID = baseUuid("2AD6")
    val SUPPORTED_POWER_RANGE: UUID = baseUuid("2AD8")
    val CONTROL_POINT: UUID = baseUuid("2AD9")
    val MACHINE_STATUS: UUID = baseUuid("2ADA")

    // Cycling Power Service (CPS)
    val CPS_SERVICE: UUID = baseUuid("1818")
    val CYCLING_POWER_MEASUREMENT: UUID = baseUuid("2A63")
    val CPS_FEATURE: UUID = baseUuid("2A65")
    val SENSOR_LOCATION: UUID = baseUuid("2A5D")
    val CPS_CONTROL_POINT: UUID = baseUuid("2A66")

    // Device Information Service (DIS)
    val DEVICE_INFO_SERVICE: UUID = baseUuid("180A")
    val MANUFACTURER_NAME: UUID = baseUuid("2A29")
    val MODEL_NUMBER: UUID = baseUuid("2A24")
    val SERIAL_NUMBER: UUID = baseUuid("2A25")
    val HARDWARE_REVISION: UUID = baseUuid("2A27")
    val FIRMWARE_REVISION: UUID = baseUuid("2A26")

    // Battery Service (BAS)
    val BATTERY_SERVICE: UUID = baseUuid("180F")
    val BATTERY_LEVEL: UUID = baseUuid("2A19")

    // Client Characteristic Configuration Descriptor (CCCD)
    val CCCD: UUID = baseUuid("2902")
}

object FtmsProtocol {
    const val MIN_GRADE_PERCENT: Double = -15.0
    const val MAX_GRADE_PERCENT: Double = 20.0

    // MARK: - Indoor Bike Data (0x2AD2) Parsing

    /**
     * Parses Bluetooth SIG FTMS Indoor Bike Data (0x2AD2) characteristic payload.
     * IMPORTANT: Bit 0 ("More Data") is INVERTED per Bluetooth SIG FTMS specification:
     * Instantaneous Speed is present when (flags & 0x0001) == 0.
     */
    fun parseIndoorBikeData(bytes: ByteArray): FtmsIndoorBikeData? {
        if (bytes.size < 2) return null

        val flags = readUInt16LE(bytes, 0)
        var offset = 2

        var instantaneousSpeedKMH: Double? = null
        var averageSpeedKMH: Double? = null
        var instantaneousCadenceRPM: Double? = null
        var averageCadenceRPM: Double? = null
        var totalDistanceMeters: Int? = null
        var resistanceLevel: Int? = null
        var instantaneousPowerWatts: Int? = null
        var averagePowerWatts: Int? = null
        var heartRateBPM: Int? = null
        var elapsedTimeSeconds: Int? = null
        var remainingTimeSeconds: Int? = null

        fun snapshot() = FtmsIndoorBikeData(
            instantaneousSpeedKMH = instantaneousSpeedKMH,
            averageSpeedKMH = averageSpeedKMH,
            instantaneousCadenceRPM = instantaneousCadenceRPM,
            averageCadenceRPM = averageCadenceRPM,
            totalDistanceMeters = totalDistanceMeters,
            resistanceLevel = resistanceLevel,
            instantaneousPowerWatts = instantaneousPowerWatts,
            averagePowerWatts = averagePowerWatts,
            heartRateBPM = heartRateBPM,
            elapsedTimeSeconds = elapsedTimeSeconds,
            remainingTimeSeconds = remainingTimeSeconds
        )

        // Bit 0 == 0 => Instantaneous Speed present (uint16, 0.01 km/h)
        if ((flags and 0x0001) == 0) {
            if (offset + 2 > bytes.size) return snapshot()
            instantaneousSpeedKMH = readUInt16LE(bytes, offset) * 0.01
            offset += 2
        }

        // Bit 1 => Average Speed present (uint16, 0.01 km/h)
        if ((flags and 0x0002) != 0) {
            if (offset + 2 > bytes.size) return snapshot()
            averageSpeedKMH = readUInt16LE(bytes, offset) * 0.01
            offset += 2
        }

        // Bit 2 => Instantaneous Cadence present (uint16, 0.5 rpm)
        if ((flags and 0x0004) != 0) {
            if (offset + 2 > bytes.size) return snapshot()
            instantaneousCadenceRPM = readUInt16LE(bytes, offset) * 0.5
            offset += 2
        }

        // Bit 3 => Average Cadence present (uint16, 0.5 rpm)
        if ((flags and 0x0008) != 0) {
            if (offset + 2 > bytes.size) return snapshot()
            averageCadenceRPM = readUInt16LE(bytes, offset) * 0.5
            offset += 2
        }

        // Bit 4 => Total Distance present (uint24, 1 m)
        if ((flags and 0x0010) != 0) {
            if (offset + 3 > bytes.size) return snapshot()
            totalDistanceMeters = (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16)
            offset += 3
        }

        // Bit 5 => Resistance Level present (sint16)
        if ((flags and 0x0020) != 0) {
            if (offset + 2 > bytes.size) return snapshot()
            resistanceLevel = readInt16LE(bytes, offset)
            offset += 2
        }

        // Bit 6 => Instantaneous Power present (sint16, 1 W)
        if ((flags and 0x0040) != 0) {
            if (offset + 2 > bytes.size) return snapshot()
            instantaneousPowerWatts = max(0, readInt16LE(bytes, offset))
            offset += 2
        }

        // Bit 7 => Average Power present (sint16, 1 W)
        if ((flags and 0x0080) != 0) {
            if (offset + 2 > bytes.size) return snapshot()
            averagePowerWatts = readInt16LE(bytes, offset)
            offset += 2
        }

        // Bit 8 => Expended Energy present (uint16 total + uint16/hr + uint8/min = 5 bytes)
        if ((flags and 0x0100) != 0) {
            if (offset + 5 > bytes.size) return snapshot()
            offset += 5
        }

        // Bit 9 => Heart Rate present (uint8, 1 bpm)
        if ((flags and 0x0200) != 0) {
            if (offset + 1 > bytes.size) return snapshot()
            val hr = bytes[offset].toInt() and 0xFF
            if (hr in 1..249) {
                heartRateBPM = hr
            }
            offset += 1
        }

        // Bit 10 => Metabolic Equivalent present (uint8)
        if ((flags and 0x0400) != 0) {
            if (offset + 1 > bytes.size) return snapshot()
            offset += 1
        }

        // Bit 11 => Elapsed Time present (uint16, 1 s)
        if ((flags and 0x0800) != 0) {
            if (offset + 2 > bytes.size) return snapshot()
            elapsedTimeSeconds = readUInt16LE(bytes, offset)
            offset += 2
        }

        // Bit 12 => Remaining Time present (uint16, 1 s)
        if ((flags and 0x1000) != 0) {
            if (offset + 2 > bytes.size) return snapshot()
            remainingTimeSeconds = readUInt16LE(bytes, offset)
            offset += 2
        }

        return snapshot()
    }

    // MARK: - Feature & Range Parsers (0x2ACC, 0x2AD5, 0x2AD6, 0x2AD8, 0x2ADA)

    fun parseFitnessMachineFeature(bytes: ByteArray): FtmsFeatureSet? {
        if (bytes.size < 8) return null
        return FtmsFeatureSet(
            rawMachineFeatures = readUInt32LE(bytes, 0),
            rawTargetSettings = readUInt32LE(bytes, 4)
        )
    }

    fun parseSupportedInclinationRange(bytes: ByteArray): FtmsInclinationRange? {
        if (bytes.size < 6) return null
        return FtmsInclinationRange(
            minPercent = readInt16LE(bytes, 0) * 0.1,
            maxPercent = readInt16LE(bytes, 2) * 0.1,
            incrementPercent = readUInt16LE(bytes, 4) * 0.1
        )
    }

    fun parseSupportedResistanceRange(bytes: ByteArray): FtmsResistanceRange? {
        if (bytes.size < 6) return null
        return FtmsResistanceRange(
            minLevel = readInt16LE(bytes, 0) * 0.1,
            maxLevel = readInt16LE(bytes, 2) * 0.1,
            increment = readUInt16LE(bytes, 4) * 0.1
        )
    }

    fun parseSupportedPowerRange(bytes: ByteArray): FtmsPowerRange? {
        if (bytes.size < 6) return null
        return FtmsPowerRange(
            minWatts = readInt16LE(bytes, 0),
            maxWatts = readInt16LE(bytes, 2),
            incrementWatts = readUInt16LE(bytes, 4)
        )
    }

    fun parseMachineStatus(bytes: ByteArray): FtmsMachineStatusEvent? {
        if (bytes.isEmpty()) return null
        val opCode = bytes[0].toInt() and 0xFF
        return when (opCode) {
            0x01 -> FtmsMachineStatusEvent.Reset
            0x02 -> {
                if (bytes.size < 2) return null
                FtmsMachineStatusEvent.StoppedOrPausedByUser(bytes[1].toInt() and 0xFF)
            }
            0x03 -> FtmsMachineStatusEvent.StoppedBySafetyKey
            0x04 -> FtmsMachineStatusEvent.StartedOrResumedByUser
            0x05 -> {
                if (bytes.size < 3) return null
                FtmsMachineStatusEvent.TargetSpeedChanged(readUInt16LE(bytes, 1) * 0.01)
            }
            0x06 -> {
                if (bytes.size < 3) return null
                FtmsMachineStatusEvent.TargetInclinationChanged(readInt16LE(bytes, 1) * 0.1)
            }
            0x07 -> {
                if (bytes.size < 2) return null
                FtmsMachineStatusEvent.TargetResistanceLevelChanged((bytes[1].toInt() and 0xFF) * 0.1)
            }
            0x08 -> {
                if (bytes.size < 3) return null
                FtmsMachineStatusEvent.TargetPowerChanged(readInt16LE(bytes, 1))
            }
            0x12 -> FtmsMachineStatusEvent.IndoorBikeSimulationChanged
            0x13 -> {
                if (bytes.size < 3) return null
                FtmsMachineStatusEvent.WheelCircumferenceChanged(readUInt16LE(bytes, 1) * 0.1)
            }
            0x14 -> {
                if (bytes.size < 2) return null
                FtmsMachineStatusEvent.SpinDownStatus(bytes[1].toInt() and 0xFF)
            }
            else -> FtmsMachineStatusEvent.Unknown(opCode)
        }
    }

    // MARK: - Control Point (0x2AD9) Command Encoders

    fun requestControl(): ByteArray = byteArrayOf(0x00)

    fun reset(): ByteArray = byteArrayOf(0x01)

    /** Op Code 0x04: Set Target Resistance Level (uint8, 0.1 resolution). */
    fun setTargetResistanceLevel(level: Double): ByteArray {
        val raw = (level * 10.0).roundToInt().coerceIn(0, 255)
        return byteArrayOf(0x04, raw.toByte())
    }

    fun setTargetPower(watts: Int): ByteArray {
        val clamped = watts.coerceIn(0, 2500)
        return byteArrayOf(
            0x05,
            (clamped and 0xFF).toByte(),
            ((clamped shr 8) and 0xFF).toByte()
        )
    }

    fun startOrResume(): ByteArray = byteArrayOf(0x07)

    fun stopOrPause(pause: Boolean): ByteArray =
        byteArrayOf(0x08, if (pause) 0x02 else 0x01)

    /**
     * Encodes FTMS Op Code 0x11: Set Indoor Bike Simulation Parameters.
     * On Wahoo KICKR BIKE PRO, the grade parameter drives BOTH electromagnetic
     * resistance AND the motorized physical tilt actuator (-15% to +20%).
     */
    fun setIndoorBikeSimulation(
        windSpeedMPS: Double = 0.0,
        gradePercent: Double,
        crr: Double = SurfaceType.pavedSmooth.crr,
        cw: Double = 0.51,
        minGrade: Double = MIN_GRADE_PERCENT,
        maxGrade: Double = MAX_GRADE_PERCENT
    ): ByteArray {
        val lowGrade = min(minGrade, maxGrade)
        val highGrade = max(minGrade, maxGrade)
        val windRaw = (windSpeedMPS * 1000.0).roundToInt().coerceIn(-32767, 32767)
        val clampedGrade = gradePercent.coerceIn(lowGrade, highGrade)
        val gradeRaw = (clampedGrade * 100.0).roundToInt()
        val crrRaw = (crr * 10_000.0).roundToInt().coerceIn(0, 255)
        val cwRaw = (cw * 100.0).roundToInt().coerceIn(0, 255)

        return byteArrayOf(
            0x11,
            (windRaw and 0xFF).toByte(),
            ((windRaw shr 8) and 0xFF).toByte(),
            (gradeRaw and 0xFF).toByte(),
            ((gradeRaw shr 8) and 0xFF).toByte(),
            (crrRaw and 0xFF).toByte(),
            (cwRaw and 0xFF).toByte()
        )
    }

    /** Op Code 0x12: Set Wheel Circumference (uint16 LE, 0.1 mm resolution). */
    fun setWheelCircumference(mm: Int): ByteArray {
        val raw = (mm * 10).coerceIn(0, 0xFFFF)
        return byteArrayOf(
            0x12,
            (raw and 0xFF).toByte(),
            ((raw shr 8) and 0xFF).toByte()
        )
    }

    /** Op Code 0x13: Start Spin Down Calibration procedure (parameter 0x01 = Start). */
    fun startSpinDown(): ByteArray = byteArrayOf(0x13, 0x01)

    fun parseControlResponse(bytes: ByteArray): FtmsControlResponse? {
        if (bytes.size < 3) return null
        if ((bytes[0].toInt() and 0xFF) != 0x80) return null
        return FtmsControlResponse(
            requestOpCode = bytes[1].toInt() and 0xFF,
            resultCode = bytes[2].toInt() and 0xFF
        )
    }

    /** CPS Control Point (0x2A66) Op Code 0x0C: Request Zero-Offset Calibration. */
    fun requestCpsZeroOffsetCalibration(): ByteArray = byteArrayOf(0x0C)

    /** Parses CPS Control Point (0x2A66) response (response code 0x20, reqOp, resultCode). */
    fun parseCpsControlResponse(bytes: ByteArray): FtmsControlResponse? {
        if (bytes.size < 3) return null
        if ((bytes[0].toInt() and 0xFF) != 0x20) return null
        return FtmsControlResponse(
            requestOpCode = bytes[1].toInt() and 0xFF,
            resultCode = bytes[2].toInt() and 0xFF
        )
    }

    // MARK: - Cycling Power Service (0x2A63) Parser

    /**
     * Parses Bluetooth SIG Cycling Power Measurement (0x2A63) characteristic payload including
     * optional pedal power balance (Bit 0/1), accumulated torque (Bit 2), wheel revolution
     * data (Bit 4), and crank revolution data (Bit 5).
     */
    fun parseCyclingPowerMeasurement(bytes: ByteArray): CpsMeasurement? {
        if (bytes.size < 4) return null

        val flags = readUInt16LE(bytes, 0)
        val power = max(0, readInt16LE(bytes, 2))
        var offset = 4

        var balancePercent: Double? = null
        var balanceRightRef: Boolean? = null
        // Bit 0: Pedal Power Balance (1 byte, 0.5% resolution); Bit 1: reference (1 = right)
        if ((flags and 0x0001) != 0) {
            if (offset + 1 > bytes.size) return CpsMeasurement(instantaneousPowerWatts = power)
            balancePercent = (bytes[offset].toInt() and 0xFF) * 0.5
            balanceRightRef = (flags and 0x0002) != 0
            offset += 1
        }

        var torqueNm: Double? = null
        // Bit 2: Accumulated Torque (uint16 LE, 1/32 Nm)
        if ((flags and 0x0004) != 0) {
            if (offset + 2 > bytes.size) {
                return CpsMeasurement(
                    instantaneousPowerWatts = power,
                    pedalPowerBalancePercent = balancePercent,
                    pedalPowerBalanceIsRightReference = balanceRightRef
                )
            }
            torqueNm = readUInt16LE(bytes, offset) / 32.0
            offset += 2
        }

        var wheelRevs: Long? = null
        var wheelTime: Int? = null
        // Bit 4: Wheel Revolution Data (uint32 LE revs + uint16 LE last event time 1/2048 s)
        if ((flags and 0x0010) != 0) {
            if (offset + 6 > bytes.size) {
                return CpsMeasurement(
                    instantaneousPowerWatts = power,
                    pedalPowerBalancePercent = balancePercent,
                    pedalPowerBalanceIsRightReference = balanceRightRef,
                    accumulatedTorqueNm = torqueNm
                )
            }
            wheelRevs = readUInt32LE(bytes, offset)
            wheelTime = readUInt16LE(bytes, offset + 4)
            offset += 6
        }

        var crankRevs: Int? = null
        var crankTime: Int? = null
        // Bit 5: Crank Revolution Data (uint16 LE revs + uint16 LE last event time 1/1024 s)
        if ((flags and 0x0020) != 0 && offset + 4 <= bytes.size) {
            crankRevs = readUInt16LE(bytes, offset)
            crankTime = readUInt16LE(bytes, offset + 2)
        }

        return CpsMeasurement(
            instantaneousPowerWatts = power,
            cumulativeCrankRevolutions = crankRevs,
            lastCrankEventTime = crankTime,
            pedalPowerBalancePercent = balancePercent,
            pedalPowerBalanceIsRightReference = balanceRightRef,
            accumulatedTorqueNm = torqueNm,
            cumulativeWheelRevolutions = wheelRevs,
            lastWheelEventTime = wheelTime
        )
    }

    // MARK: - Little-Endian Helpers

    fun readUInt16LE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    fun readInt16LE(bytes: ByteArray, offset: Int): Int =
        readUInt16LE(bytes, offset).toShort().toInt()

    fun readUInt32LE(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
}
