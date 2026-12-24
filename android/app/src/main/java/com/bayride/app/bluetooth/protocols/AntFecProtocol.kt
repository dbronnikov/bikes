package com.bayride.app.bluetooth.protocols

import java.util.UUID
import kotlin.math.roundToInt

object AntFecUuids {
    val SERVICE: UUID = UUID.fromString("6E40FEC1-B5A3-F393-E0A9-E50E24DCCA9E")
    val FE2C_RX: UUID = UUID.fromString("6E40FEC2-B5A3-F393-E0A9-E50E24DCCA9E") // trainer -> app notify
    val FE2C_TX: UUID = UUID.fromString("6E40FEC3-B5A3-F393-E0A9-E50E24DCCA9E") // app -> trainer write
}

data class AntFecGeneralData(
    val elapsedTimeSeconds: Double,
    val distanceMeters: Int,
    val speedKMH: Double?,
    val heartRateBPM: Int?,
    val feState: Int
)

data class AntFecStationaryBikeData(
    val updateEventCount: Int,
    val instantaneousCadenceRPM: Double?,
    val accumulatedPowerWatts: Int,
    val instantaneousPowerWatts: Int?,
    val trainerStatusBits: Int,
    val targetPowerLimitFlag: Int
)

data class AntFecCapabilities(
    val maxResistanceNewtons: Int?,
    val supportsBasicResistance: Boolean,
    val supportsTargetPower: Boolean,
    val supportsSimulation: Boolean
)

data class AntFecCommandStatus(
    val lastReceivedCommandID: Int,
    val sequenceNumber: Int,
    val statusByte: Int
) {
    val isSuccess: Boolean get() = statusByte == 0x00
}

data class AntFecGeneralSettings(
    val cycleLengthMeters: Double?,
    val inclinePercent: Double?,
    val resistanceLevelPercent: Double?
)

data class AntFecManufacturerInfo(
    val hwRevision: Int,
    val manufacturerID: Int,
    val modelNumber: Int
)

data class AntFecProductInfo(
    val swRevision: String,
    val serialNumber: Long?
)

data class AntFecTacxRoadSurface(
    val patternRaw: Int,
    val intensity: Int
)

sealed class AntFecFrame {
    data class GeneralData(val data: AntFecGeneralData) : AntFecFrame()
    data class GeneralSettings(val data: AntFecGeneralSettings) : AntFecFrame()
    data class StationaryBikeData(val data: AntFecStationaryBikeData) : AntFecFrame()
    data class Capabilities(val data: AntFecCapabilities) : AntFecFrame()
    data class CommandStatus(val data: AntFecCommandStatus) : AntFecFrame()
    data class ManufacturerInfo(val data: AntFecManufacturerInfo) : AntFecFrame()
    data class ProductInfo(val data: AntFecProductInfo) : AntFecFrame()
    data class TacxRoadSurface(val data: AntFecTacxRoadSurface) : AntFecFrame()
    data class Unknown(val pageNumber: Int) : AntFecFrame()
}

/**
 * Full ANT+ FE-C over BLE frame codec (sync 0xA4, length 0x09, msgID 0x4F/0x4E,
 * channel 0x05, 8-byte data page payload, XOR checksum).
 * Supports Pages 16, 17, 25, 48, 49, 50, 51, 54, 55, 70, 71, 80, 81, and 252 (Tacx Road Feel).
 */
object AntFecProtocol {
    const val SYNC_BYTE: Int = 0xA4
    const val FRAME_LENGTH_FIELD: Int = 0x09
    const val MESSAGE_ID_ACKNOWLEDGED: Int = 0x4F
    const val MESSAGE_ID_BROADCAST: Int = 0x4E
    const val DEFAULT_CHANNEL: Int = 0x05

    fun xorChecksum(bytes: ByteArray, start: Int = 0, end: Int = bytes.size): Int {
        var acc = 0
        for (i in start until end) {
            acc = acc xor (bytes[i].toInt() and 0xFF)
        }
        return acc and 0xFF
    }

    fun encodeFrame(
        payload: ByteArray,
        messageID: Int = MESSAGE_ID_ACKNOWLEDGED,
        channel: Int = DEFAULT_CHANNEL
    ): ByteArray {
        val frame = ByteArray(13)
        frame[0] = SYNC_BYTE.toByte()
        frame[1] = FRAME_LENGTH_FIELD.toByte()
        frame[2] = messageID.toByte()
        frame[3] = channel.toByte()
        for (i in 0 until 8) {
            frame[4 + i] = if (i < payload.size) payload[i] else 0xFF.toByte()
        }
        frame[12] = xorChecksum(frame, 0, 12).toByte()
        return frame
    }

    /**
     * Parses either a complete 13-byte ANT+ FE-C frame (validating sync, length,
     * and XOR checksum) or a raw 8-byte data page payload fallback.
     */
    fun parseFrame(bytes: ByteArray): AntFecFrame? {
        val p: ByteArray = if (bytes.size == 8) {
            bytes
        } else {
            if (bytes.size != 13) return null
            if ((bytes[0].toInt() and 0xFF) != SYNC_BYTE) return null
            if ((bytes[1].toInt() and 0xFF) != FRAME_LENGTH_FIELD) return null
            val msgId = bytes[2].toInt() and 0xFF
            if (msgId != MESSAGE_ID_ACKNOWLEDGED && msgId != MESSAGE_ID_BROADCAST) return null
            val expected = xorChecksum(bytes, 0, 12)
            if ((bytes[12].toInt() and 0xFF) != expected) return null
            bytes.copyOfRange(4, 12)
        }

        fun u8(i: Int): Int = p[i].toInt() and 0xFF
        fun u16(i: Int): Int = u8(i) or (u8(i + 1) shl 8)
        fun s16(i: Int): Int = u16(i).toShort().toInt()
        fun u32(i: Int): Long =
            (p[i].toLong() and 0xFFL) or
                ((p[i + 1].toLong() and 0xFFL) shl 8) or
                ((p[i + 2].toLong() and 0xFFL) shl 16) or
                ((p[i + 3].toLong() and 0xFFL) shl 24)

        return when (val pageNumber = u8(0)) {
            0x10 -> { // Page 16: General FE Data
                val elapsed = u8(2) * 0.25
                val distance = u8(3)
                val rawSpeed = u16(4)
                val speedKMH = if (rawSpeed == 0xFFFF) null else rawSpeed * 0.0036
                val hrRaw = u8(6)
                val hr = if (hrRaw in 1..249) hrRaw else null
                val feState = (u8(7) ushr 4) and 0x07
                AntFecFrame.GeneralData(
                    AntFecGeneralData(
                        elapsedTimeSeconds = elapsed,
                        distanceMeters = distance,
                        speedKMH = speedKMH,
                        heartRateBPM = hr,
                        feState = feState
                    )
                )
            }

            0x11 -> { // Page 17: General Settings
                val cycleLength = if (u8(3) == 0xFF) null else u8(3) * 0.01
                val rawIncline = s16(4)
                val incline = if (rawIncline == 0x7FFF) null else rawIncline * 0.01
                val resistance = if (u8(6) == 0xFF) null else u8(6) * 0.5
                AntFecFrame.GeneralSettings(
                    AntFecGeneralSettings(
                        cycleLengthMeters = cycleLength,
                        inclinePercent = incline,
                        resistanceLevelPercent = resistance
                    )
                )
            }

            0x19 -> { // Page 25: Specific Trainer / Stationary Bike Data
                val eventCount = u8(1)
                val cadence = if (u8(2) == 0xFF) null else u8(2).toDouble()
                val accumPower = u16(3)
                val rawInstPower = u8(5) or ((u8(6) and 0x0F) shl 8)
                val instPower = if (rawInstPower == 0x0FFF) null else rawInstPower
                val statusBits = (u8(6) ushr 4) and 0x0F
                val limitFlag = u8(7) and 0x03
                AntFecFrame.StationaryBikeData(
                    AntFecStationaryBikeData(
                        updateEventCount = eventCount,
                        instantaneousCadenceRPM = cadence,
                        accumulatedPowerWatts = accumPower,
                        instantaneousPowerWatts = instPower,
                        trainerStatusBits = statusBits,
                        targetPowerLimitFlag = limitFlag
                    )
                )
            }

            0x36 -> { // Page 54: FE Capabilities
                val rawMaxRes = u16(5)
                val maxRes = if (rawMaxRes == 0xFFFF) null else rawMaxRes
                val caps = u8(7)
                AntFecFrame.Capabilities(
                    AntFecCapabilities(
                        maxResistanceNewtons = maxRes,
                        supportsBasicResistance = (caps and 0x01) != 0,
                        supportsTargetPower = (caps and 0x02) != 0,
                        supportsSimulation = (caps and 0x04) != 0
                    )
                )
            }

            0x47 -> { // Page 71: Command Status
                AntFecFrame.CommandStatus(
                    AntFecCommandStatus(
                        lastReceivedCommandID = u8(1),
                        sequenceNumber = u8(2),
                        statusByte = u8(3)
                    )
                )
            }

            0x50 -> { // Page 80: Manufacturer's Identification
                AntFecFrame.ManufacturerInfo(
                    AntFecManufacturerInfo(
                        hwRevision = u8(3),
                        manufacturerID = u16(4),
                        modelNumber = u16(6)
                    )
                )
            }

            0x51 -> { // Page 81: Product Information
                val swSupplemental = u8(2)
                val swMain = u8(3)
                val swRevision = if (swSupplemental == 0xFF) "$swMain" else "$swMain.$swSupplemental"
                val rawSerial = u32(4)
                val serialNumber = if (rawSerial == 0xFFFF_FFFFL) null else rawSerial
                AntFecFrame.ProductInfo(
                    AntFecProductInfo(
                        swRevision = swRevision,
                        serialNumber = serialNumber
                    )
                )
            }

            0xFC -> { // Page 252: Garmin Tacx NEO Road Feel
                AntFecFrame.TacxRoadSurface(
                    AntFecTacxRoadSurface(
                        patternRaw = u8(5),
                        intensity = u8(6)
                    )
                )
            }

            else -> AntFecFrame.Unknown(pageNumber)
        }
    }

    // MARK: - Data Page Encoders

    /** Page 48 (0x30): Basic Resistance (0.5% resolution, 0..100%). */
    fun encodeBasicResistance(percent: Double): ByteArray {
        val clamped = percent.coerceIn(0.0, 100.0)
        val raw = (clamped * 2.0).roundToInt().coerceIn(0, 200)
        return encodeFrame(
            byteArrayOf(0x30, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), raw.toByte())
        )
    }

    /** Page 49 (0x31): Target Power (0.25 W resolution, 0..4000 W). */
    fun encodeTargetPower(watts: Int): ByteArray {
        val clamped = watts.coerceIn(0, 4000)
        val raw = clamped * 4
        return encodeFrame(
            byteArrayOf(
                0x31, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                (raw and 0xFF).toByte(),
                ((raw ushr 8) and 0xFF).toByte()
            )
        )
    }

    /** Page 50 (0x32): Wind Resistance. */
    fun encodeWindResistance(
        coefficientKgM: Double = 0.51,
        windSpeedKMH: Double = 0.0,
        draftingFactor: Double = 1.0
    ): ByteArray {
        val coeffRaw = (coefficientKgM * 100.0).roundToInt().coerceIn(0, 186)
        val windRaw = (windSpeedKMH + 127.0).roundToInt().coerceIn(0, 254)
        val draftRaw = (draftingFactor * 100.0).roundToInt().coerceIn(0, 100)
        return encodeFrame(
            byteArrayOf(
                0x32, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                coeffRaw.toByte(), windRaw.toByte(), draftRaw.toByte()
            )
        )
    }

    /** Page 51 (0x33): Track Resistance (grade in 0.01% with +200% offset; crr in 5e-5 units). */
    fun encodeTrackResistance(gradePercent: Double, crr: Double = 0.004): ByteArray {
        val clampedGrade = gradePercent.coerceIn(-200.0, 200.0)
        val gradeRaw = ((clampedGrade + 200.0) * 100.0).roundToInt().coerceIn(0, 40_000)
        val crrRaw = (crr / 0.00005).roundToInt().coerceIn(0, 254)
        return encodeFrame(
            byteArrayOf(
                0x33, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                (gradeRaw and 0xFF).toByte(),
                ((gradeRaw ushr 8) and 0xFF).toByte(),
                crrRaw.toByte()
            )
        )
    }

    /** Page 55 (0x37): User Configuration. */
    fun encodeUserConfiguration(
        riderWeightKg: Double,
        bikeWeightKg: Double = 8.0,
        wheelDiameterMeters: Double = 0.70
    ): ByteArray {
        val userRaw = (riderWeightKg * 100.0).roundToInt().coerceIn(0, 65_534)
        val bikeRaw = (bikeWeightKg / 0.05).roundToInt().coerceIn(0, 0x0FFE)
        val wheelMMTotal = (wheelDiameterMeters * 1000.0).roundToInt().coerceAtLeast(0)
        val wheelCM = (wheelMMTotal / 10).coerceIn(0, 254)
        val wheelOffsetMM = (wheelMMTotal % 10).coerceIn(0, 10)

        val byte4 = ((bikeRaw and 0x0F) shl 4) or (wheelOffsetMM and 0x0F)
        val byte5 = (bikeRaw ushr 4) and 0xFF
        return encodeFrame(
            byteArrayOf(
                0x37,
                (userRaw and 0xFF).toByte(),
                ((userRaw ushr 8) and 0xFF).toByte(),
                0xFF.toByte(),
                byte4.toByte(),
                byte5.toByte(),
                wheelCM.toByte(),
                0x00
            )
        )
    }

    /** Page 70 (0x46): Request Data Page (single transmission). */
    fun encodeRequestDataPage(pageNumber: Int): ByteArray =
        encodeFrame(
            byteArrayOf(
                0x46, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                0x01, (pageNumber and 0xFF).toByte(), 0x01
            )
        )

    /** Page 252 (0xFC): Garmin Tacx NEO Road Feel surface simulation. */
    fun encodeTacxRoadSurface(patternCode: Int, intensityPercent: Int): ByteArray {
        val clamped = intensityPercent.coerceIn(0, 100)
        val intensityByte = if (patternCode == 0) {
            0
        } else {
            ((clamped / 100.0) * 255.0).roundToInt().coerceIn(0, 255)
        }
        return encodeFrame(
            byteArrayOf(
                0xFC.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                (patternCode and 0xFF).toByte(),
                intensityByte.toByte(),
                0xFF.toByte()
            )
        )
    }
}
