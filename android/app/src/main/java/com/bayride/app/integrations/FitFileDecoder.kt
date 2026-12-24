package com.bayride.app.integrations

import com.bayride.app.engine.RouteEngine
import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TrailRoute
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

sealed class FitDecoderException(message: String) : Exception(message) {
    class TooShort : FitDecoderException("The FIT file is truncated or too short to be valid.")
    class InvalidHeader : FitDecoderException("The FIT file header size is invalid.")
    class InvalidSignature : FitDecoderException("The file is missing a valid .FIT signature.")
    class CrcMismatch : FitDecoderException("The FIT file failed its CRC-16 integrity check.")
    class UnsupportedArchitecture : FitDecoderException("The FIT file uses an unsupported byte architecture.")
    class TooFewTrackPoints : FitDecoderException("The FIT file must contain at least 2 valid GPS track points.")
}

data class DecodedFitSummary(
    val fileType: Int?,
    val manufacturerId: Int?,
    val productId: Int?,
    val courseName: String?,
    val recordCount: Int,
    val deviceInfoCount: Int,
    val sport: Int?,
    val subSport: Int?,
    val totalDistanceMeters: Double?,
    val totalAscentMeters: Double?
)

/**
 * Pure-Kotlin binary Garmin FIT 2.0 course and activity decoder.
 * Matches iOS `FITFileDecoder.swift`.
 */
object FitFileDecoder {
    private data class FieldSpec(
        val num: Int,
        val size: Int,
        val baseType: Int
    )

    private data class DefSpec(
        val globalMessageNum: Int,
        val isBigEndian: Boolean,
        val fields: List<FieldSpec>,
        val devPayloadBytes: Int
    )

    private data class RawTrackPoint(
        val latitude: Double,
        val longitude: Double,
        val elevationMeters: Double,
        val distanceMeters: Double?
    )

    private data class ParsedContent(
        var fileType: Int? = null,
        var manufacturerId: Int? = null,
        var productId: Int? = null,
        var courseName: String? = null,
        var recordCount: Int = 0,
        var deviceInfoCount: Int = 0,
        var sport: Int? = null,
        var subSport: Int? = null,
        var totalDistanceMeters: Double? = null,
        var totalAscentMeters: Double? = null,
        val trackPoints: MutableList<RawTrackPoint> = mutableListOf()
    )

    // MARK: - Public API

    fun inspectMetadata(bytes: ByteArray): Result<DecodedFitSummary> = runCatching {
        val parsed = parseBinary(bytes)
        DecodedFitSummary(
            fileType = parsed.fileType,
            manufacturerId = parsed.manufacturerId,
            productId = parsed.productId,
            courseName = parsed.courseName,
            recordCount = parsed.recordCount,
            deviceInfoCount = parsed.deviceInfoCount,
            sport = parsed.sport,
            subSport = parsed.subSport,
            totalDistanceMeters = parsed.totalDistanceMeters,
            totalAscentMeters = parsed.totalAscentMeters
        )
    }

    fun parseRoute(
        bytes: ByteArray,
        fallbackName: String = "Imported FIT Route",
        surfaceType: SurfaceType = SurfaceType.pavedSmooth
    ): Result<TrailRoute> = runCatching {
        val parsed = parseBinary(bytes)
        val rawPoints = parsed.trackPoints
        if (rawPoints.size < 2) {
            throw FitDecoderException.TooFewTrackPoints()
        }

        // Deduplicate nearly identical consecutive points (matching GpxParser behavior)
        val filtered = mutableListOf(rawPoints[0])
        for (i in 1 until rawPoints.size) {
            val prev = filtered.last()
            val curr = rawPoints[i]
            val d = RouteEngine.haversineMeters(
                lat1 = prev.latitude,
                lon1 = prev.longitude,
                lat2 = curr.latitude,
                lon2 = curr.longitude
            )
            if (d >= 1.0) {
                filtered.add(curr)
            }
        }
        if (filtered.size < 2) {
            throw FitDecoderException.TooFewTrackPoints()
        }

        val distances = DoubleArray(filtered.size)
        for (i in 1 until filtered.size) {
            val d = RouteEngine.haversineMeters(
                lat1 = filtered[i - 1].latitude,
                lon1 = filtered[i - 1].longitude,
                lat2 = filtered[i].latitude,
                lon2 = filtered[i].longitude
            )
            distances[i] = distances[i - 1] + d
        }

        val rawElevations = DoubleArray(filtered.size) { filtered[it].elevationMeters }
        val smoothedElevs = RouteEngine.gaussianSmooth(
            distances = distances,
            values = rawElevations,
            sigmaMeters = 40.0
        )

        val points = ArrayList<RoutePoint>(filtered.size)
        var totalGain = 0.0
        var totalLoss = 0.0
        var maxGrade = -100.0

        for (i in filtered.indices) {
            val p = filtered[i]
            val elev = smoothedElevs[i]
            val dist = distances[i]

            if (i > 0) {
                val deltaElev = smoothedElevs[i] - smoothedElevs[i - 1]
                if (deltaElev > 0.0) totalGain += deltaElev else totalLoss += abs(deltaElev)
            }

            val ds: Double
            val de: Double
            when (i) {
                0 -> {
                    ds = distances[1] - distances[0]
                    de = smoothedElevs[1] - smoothedElevs[0]
                }
                filtered.lastIndex -> {
                    ds = distances[i] - distances[i - 1]
                    de = smoothedElevs[i] - smoothedElevs[i - 1]
                }
                else -> {
                    ds = distances[i + 1] - distances[i - 1]
                    de = smoothedElevs[i + 1] - smoothedElevs[i - 1]
                }
            }
            val rawGrade = if (ds > 0.5) (de / ds) * 100.0 else 0.0
            val grade = rawGrade.coerceIn(-15.0, 20.0)
            maxGrade = max(maxGrade, grade)

            val heading = if (i < filtered.lastIndex) {
                RouteEngine.bearingDegrees(
                    lat1 = p.latitude,
                    lon1 = p.longitude,
                    lat2 = filtered[i + 1].latitude,
                    lon2 = filtered[i + 1].longitude
                )
            } else {
                RouteEngine.bearingDegrees(
                    lat1 = filtered[i - 1].latitude,
                    lon1 = filtered[i - 1].longitude,
                    lat2 = p.latitude,
                    lon2 = p.longitude
                )
            }

            points.add(
                RoutePoint(
                    latitude = p.latitude,
                    longitude = p.longitude,
                    elevationMeters = elev,
                    distanceMeters = dist,
                    gradePercent = grade,
                    headingDegrees = heading
                )
            )
        }

        val totalDist = distances.last()
        val netElev = smoothedElevs.last() - smoothedElevs.first()
        val avgGrade = if (totalDist > 0.0) (netElev / totalDist) * 100.0 else 0.0

        val difficulty = when {
            totalGain >= 700.0 || totalDist >= 30_000.0 -> RouteDifficulty.epic
            totalGain >= 350.0 || maxGrade >= 10.0 -> RouteDifficulty.hard
            totalGain >= 150.0 || totalDist >= 12_000.0 -> RouteDifficulty.moderate
            else -> RouteDifficulty.easy
        }

        val cleanName = parsed.courseName?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackName
        val slug = "fit_" + UUID.randomUUID().toString().take(8).lowercase(Locale.US)

        TrailRoute(
            id = slug,
            name = cleanName,
            region = "Imported FIT",
            subtitle = String.format(Locale.US, "%.1f km • %.0f m gain", totalDist / 1000.0, totalGain),
            description = "Custom route imported from a Garmin FIT file.",
            difficulty = difficulty,
            surfaceType = surfaceType,
            elevationSource = "FIT Course",
            totalDistanceMeters = totalDist,
            totalElevationGainMeters = totalGain,
            totalElevationLossMeters = totalLoss,
            maxGradePercent = if (maxGrade == -100.0) 0.0 else maxGrade,
            averageGradePercent = avgGrade,
            isCustom = true,
            points = points
        )
    }

    fun parseRoute(
        file: File,
        surfaceType: SurfaceType = SurfaceType.pavedSmooth
    ): Result<TrailRoute> {
        val bytes = runCatching { file.readBytes() }.getOrElse { return Result.failure(it) }
        val fallback = file.nameWithoutExtension
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifEmpty { "Imported FIT Route" }
        return parseRoute(bytes, fallbackName = fallback, surfaceType = surfaceType)
    }

    // MARK: - Binary Decoder

    private fun parseBinary(bytes: ByteArray): ParsedContent {
        if (bytes.size < 14) {
            throw FitDecoderException.TooShort()
        }

        val headerSize = bytes[0].toInt() and 0xFF
        if (headerSize != 12 && headerSize != 14) {
            throw FitDecoderException.InvalidHeader()
        }
        if (headerSize + 2 > bytes.size) {
            throw FitDecoderException.TooShort()
        }

        // Verify ".FIT" signature at bytes 8..11
        val signature = ".FIT".toByteArray(Charsets.US_ASCII)
        for (i in 0..3) {
            if (bytes[8 + i] != signature[i]) {
                throw FitDecoderException.InvalidSignature()
            }
        }

        // Verify header CRC-16 when headerSize == 14 and header CRC != 0
        if (headerSize == 14) {
            val headerCrc = readUInt16(bytes, offset = 12, bigEndian = false)
            if (headerCrc != 0) {
                val expectedHeaderCrc = FitFileEncoder.crc16(bytes, start = 0, end = 12)
                if (headerCrc != expectedHeaderCrc) {
                    throw FitDecoderException.CrcMismatch()
                }
            }
        }

        val dataSizeLong = readUInt32(bytes, offset = 4, bigEndian = false)
        if (dataSizeLong > Int.MAX_VALUE.toLong()) {
            throw FitDecoderException.TooShort()
        }
        val dataSize = dataSizeLong.toInt()
        val payloadEnd = headerSize + dataSize
        if (dataSize < 0 || payloadEnd + 2 > bytes.size) {
            throw FitDecoderException.TooShort()
        }

        // Verify trailing file CRC-16 over header + payload
        val expectedFileCrc = FitFileEncoder.crc16(bytes, start = 0, end = payloadEnd)
        val actualFileCrc = readUInt16(bytes, offset = payloadEnd, bigEndian = false)
        if (actualFileCrc != expectedFileCrc) {
            throw FitDecoderException.CrcMismatch()
        }

        val defs = HashMap<Int, DefSpec>()
        val result = ParsedContent()
        var offset = headerSize

        while (offset < payloadEnd) {
            val header = bytes[offset].toInt() and 0xFF
            offset += 1

            val isCompressedTimestamp = (header and 0x80) != 0
            val isDefinition = !isCompressedTimestamp && ((header and 0x40) != 0)

            if (isDefinition) {
                val hasDeveloperData = (header and 0x20) != 0
                val local = header and 0x0F

                if (offset + 5 > payloadEnd) throw FitDecoderException.TooShort()
                offset += 1 // reserved
                val arch = bytes[offset].toInt() and 0xFF
                offset += 1
                if (arch != 0 && arch != 1) {
                    throw FitDecoderException.UnsupportedArchitecture()
                }
                val isBigEndian = (arch == 1)

                val globalNum = readUInt16(bytes, offset = offset, bigEndian = isBigEndian)
                offset += 2
                val fieldCount = bytes[offset].toInt() and 0xFF
                offset += 1

                if (offset + fieldCount * 3 > payloadEnd) throw FitDecoderException.TooShort()
                val fields = ArrayList<FieldSpec>(fieldCount)
                repeat(fieldCount) {
                    fields.add(
                        FieldSpec(
                            num = bytes[offset].toInt() and 0xFF,
                            size = bytes[offset + 1].toInt() and 0xFF,
                            baseType = bytes[offset + 2].toInt() and 0xFF
                        )
                    )
                    offset += 3
                }

                var devPayloadBytes = 0
                if (hasDeveloperData) {
                    if (offset + 1 > payloadEnd) throw FitDecoderException.TooShort()
                    val devFieldCount = bytes[offset].toInt() and 0xFF
                    offset += 1
                    if (offset + devFieldCount * 3 > payloadEnd) throw FitDecoderException.TooShort()
                    repeat(devFieldCount) {
                        devPayloadBytes += bytes[offset + 1].toInt() and 0xFF
                        offset += 3
                    }
                }

                defs[local] = DefSpec(
                    globalMessageNum = globalNum,
                    isBigEndian = isBigEndian,
                    fields = fields,
                    devPayloadBytes = devPayloadBytes
                )
            } else {
                val local = if (isCompressedTimestamp) (header ushr 5) and 0x03 else header and 0x0F
                val def = defs[local] ?: throw FitDecoderException.InvalidHeader()

                val totalDataSize = def.fields.sumOf { it.size } + def.devPayloadBytes
                if (offset + totalDataSize > payloadEnd) {
                    throw FitDecoderException.TooShort()
                }

                val fieldRanges = HashMap<Int, IntRange>(def.fields.size)
                for (f in def.fields) {
                    fieldRanges[f.num] = offset until (offset + f.size)
                    offset += f.size
                }
                offset += def.devPayloadBytes

                handleDataMessage(
                    globalNum = def.globalMessageNum,
                    isBigEndian = def.isBigEndian,
                    bytes = bytes,
                    fieldRanges = fieldRanges,
                    result = result
                )
            }
        }

        return result
    }

    private fun handleDataMessage(
        globalNum: Int,
        isBigEndian: Boolean,
        bytes: ByteArray,
        fieldRanges: Map<Int, IntRange>,
        result: ParsedContent
    ) {
        when (globalNum) {
            0 -> { // file_id
                fieldRanges[0]?.takeIf { !it.isEmpty() }?.let {
                    result.fileType = bytes[it.first].toInt() and 0xFF
                }
                fieldRanges[1]?.takeIf { it.count() >= 2 }?.let {
                    val v = readUInt16(bytes, it.first, isBigEndian)
                    if (v != 0xFFFF) result.manufacturerId = v
                }
                fieldRanges[2]?.takeIf { it.count() >= 2 }?.let {
                    val v = readUInt16(bytes, it.first, isBigEndian)
                    if (v != 0xFFFF) result.productId = v
                }
            }

            31 -> { // course
                fieldRanges[5]?.takeIf { !it.isEmpty() }?.let {
                    val name = decodeFitString(bytes, it)
                    if (name.isNotEmpty()) {
                        result.courseName = name
                    }
                }
            }

            20 -> { // record
                result.recordCount += 1

                var latDeg: Double? = null
                var lonDeg: Double? = null
                fieldRanges[0]?.takeIf { it.count() >= 4 }?.let {
                    val raw = readInt32(bytes, it.first, isBigEndian)
                    if (raw != Int.MAX_VALUE && raw != Int.MIN_VALUE) {
                        val deg = raw.toDouble() * 180.0 / 2_147_483_648.0
                        if (deg in -90.0..90.0) latDeg = deg
                    }
                }
                fieldRanges[1]?.takeIf { it.count() >= 4 }?.let {
                    val raw = readInt32(bytes, it.first, isBigEndian)
                    if (raw != Int.MAX_VALUE && raw != Int.MIN_VALUE) {
                        val deg = raw.toDouble() * 180.0 / 2_147_483_648.0
                        if (deg in -180.0..180.0) lonDeg = deg
                    }
                }

                val lat = latDeg ?: return
                val lon = lonDeg ?: return

                var elevMeters = 0.0
                val rEnhAlt = fieldRanges[78]
                val rAlt = fieldRanges[2]
                if (rEnhAlt != null && rEnhAlt.count() >= 4) {
                    val raw = readUInt32(bytes, rEnhAlt.first, isBigEndian)
                    if (raw != 0xFFFF_FFFFL) {
                        elevMeters = raw.toDouble() / 5.0 - 500.0
                    }
                } else if (rAlt != null && rAlt.count() >= 2) {
                    val raw = readUInt16(bytes, rAlt.first, isBigEndian)
                    if (raw != 0xFFFF) {
                        elevMeters = raw.toDouble() / 5.0 - 500.0
                    }
                }

                var distMeters: Double? = null
                fieldRanges[5]?.takeIf { it.count() >= 4 }?.let {
                    val raw = readUInt32(bytes, it.first, isBigEndian)
                    if (raw != 0xFFFF_FFFFL) {
                        distMeters = raw.toDouble() / 100.0
                    }
                }

                result.trackPoints.add(
                    RawTrackPoint(
                        latitude = lat,
                        longitude = lon,
                        elevationMeters = elevMeters,
                        distanceMeters = distMeters
                    )
                )
            }

            23 -> { // device_info
                result.deviceInfoCount += 1
            }

            18 -> { // session
                fieldRanges[5]?.takeIf { !it.isEmpty() }?.let {
                    val v = bytes[it.first].toInt() and 0xFF
                    if (v != 0xFF) result.sport = v
                }
                fieldRanges[6]?.takeIf { !it.isEmpty() }?.let {
                    val v = bytes[it.first].toInt() and 0xFF
                    if (v != 0xFF) result.subSport = v
                }
                fieldRanges[9]?.takeIf { it.count() >= 4 }?.let {
                    val raw = readUInt32(bytes, it.first, isBigEndian)
                    if (raw != 0xFFFF_FFFFL) {
                        result.totalDistanceMeters = raw.toDouble() / 100.0
                    }
                }
                fieldRanges[22]?.takeIf { it.count() >= 2 }?.let {
                    val raw = readUInt16(bytes, it.first, isBigEndian)
                    if (raw != 0xFFFF) {
                        result.totalAscentMeters = raw.toDouble()
                    }
                }
            }
        }
    }

    // MARK: - Primitive Readers (internal so GhostFileCodec can share)

    internal fun readUInt16(bytes: ByteArray, offset: Int, bigEndian: Boolean): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        return if (bigEndian) (b0 shl 8) or b1 else b0 or (b1 shl 8)
    }

    internal fun readUInt32(bytes: ByteArray, offset: Int, bigEndian: Boolean): Long {
        val b0 = bytes[offset].toLong() and 0xFFL
        val b1 = bytes[offset + 1].toLong() and 0xFFL
        val b2 = bytes[offset + 2].toLong() and 0xFFL
        val b3 = bytes[offset + 3].toLong() and 0xFFL
        return if (bigEndian) {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        } else {
            b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }
    }

    internal fun readInt32(bytes: ByteArray, offset: Int, bigEndian: Boolean): Int =
        readUInt32(bytes, offset, bigEndian).toInt()

    internal fun decodeFitString(bytes: ByteArray, range: IntRange): String {
        val start = range.first
        val endExclusive = min(bytes.size, range.last + 1)
        var length = 0
        while (start + length < endExclusive && bytes[start + length] != 0.toByte()) {
            length += 1
        }
        return if (length == 0) "" else String(bytes, start, length, Charsets.UTF_8).trim()
    }
}
