package com.bayride.app.integrations

import com.bayride.app.engine.RouteEngine
import com.bayride.app.model.GhostFilePayload
import com.bayride.app.model.GhostSample
import com.bayride.app.model.GhostSource
import com.bayride.app.model.GhostTrack
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import java.util.UUID
import javax.xml.parsers.SAXParserFactory
import kotlin.math.max
import kotlin.math.roundToInt

sealed class GhostCodecException(message: String) : Exception(message) {
    class StravaExportForbidden : GhostCodecException(
        "Strava-sourced ghosts cannot be exported or shared. Export a local BayRide ride instead."
    )

    class UnsupportedSource(source: GhostSource) : GhostCodecException(
        "Only local BayRide ride ghosts can be exported (got ${source.displayName})."
    )

    class InvalidFormat(message: String) : GhostCodecException(message)
}

/**
 * Cross-platform codec for `.bayride-ghost` JSON (`bayride-ghost-v1`) and timed `.gpx` imports.
 *
 * STRICT COMPLIANCE: [encode] refuses to serialize any [GhostTrack] whose `source` is not
 * [GhostSource.LocalHistory].
 */
object GhostFileCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    /**
     * Encodes a [GhostTrack] into UTF-8 `.bayride-ghost` JSON bytes.
     * Fails with [GhostCodecException.StravaExportForbidden] for Strava-sourced ghosts or
     * [GhostCodecException.UnsupportedSource] for any non-[GhostSource.LocalHistory] ghost.
     */
    fun encode(track: GhostTrack): Result<ByteArray> = runCatching {
        when (track.source) {
            GhostSource.StravaEffort -> throw GhostCodecException.StravaExportForbidden()
            GhostSource.LocalHistory -> Unit
            else -> throw GhostCodecException.UnsupportedSource(track.source)
        }
        if (track.samples.size < 2) {
            throw GhostCodecException.InvalidFormat("Ghost track must contain at least 2 samples.")
        }
        val payload = GhostFilePayload(
            format = GhostFilePayload.FORMAT_V1,
            id = track.id,
            name = track.name,
            source = track.source,
            routeId = track.routeId,
            routeName = track.routeName,
            segmentId = track.segmentId,
            segmentName = track.segmentName,
            createdAt = track.createdAt,
            totalDistanceMeters = track.totalDistanceMeters,
            totalElapsedSeconds = track.totalElapsedSeconds,
            averagePowerWatts = track.averagePowerWatts,
            samples = track.samples
        )
        json.encodeToString(payload).toByteArray(Charsets.UTF_8)
    }

    fun encodeToString(track: GhostTrack): Result<String> =
        encode(track).map { it.toString(Charsets.UTF_8) }

    /**
     * Decodes a `.bayride-ghost` (`bayride-ghost-v1`) JSON payload into a [GhostTrack].
     * Imported tracks are always tagged with [GhostSource.ImportedFile] so they cannot be re-exported.
     */
    fun decodeBayRideGhost(bytes: ByteArray): Result<GhostTrack> = runCatching {
        val raw = bytes.toString(Charsets.UTF_8)
        decodeBayRideGhost(raw).getOrThrow()
    }

    fun decodeBayRideGhost(rawJson: String): Result<GhostTrack> = runCatching {
        val payload = json.decodeFromString<GhostFilePayload>(rawJson)
        if (payload.format != GhostFilePayload.FORMAT_V1) {
            throw GhostCodecException.InvalidFormat(
                "Unsupported ghost format '${payload.format}'. Expected '${GhostFilePayload.FORMAT_V1}'."
            )
        }
        if (payload.samples.size < 2) {
            throw GhostCodecException.InvalidFormat("Ghost file contains fewer than 2 samples.")
        }
        val sorted = payload.samples.sortedBy { it.distanceMeters }
        val totalDist = max(payload.totalDistanceMeters, sorted.last().distanceMeters)
        val totalElapsed = max(payload.totalElapsedSeconds, sorted.last().elapsedSeconds)
        GhostTrack(
            id = payload.id.ifBlank { UUID.randomUUID().toString() },
            name = payload.name.ifBlank { "Imported Ghost" },
            source = GhostSource.ImportedFile,
            routeId = payload.routeId,
            routeName = payload.routeName,
            segmentId = payload.segmentId,
            segmentName = payload.segmentName,
            createdAt = payload.createdAt.ifBlank { Instant.now().toString() },
            totalDistanceMeters = totalDist,
            totalElapsedSeconds = totalElapsed,
            averagePowerWatts = payload.averagePowerWatts,
            samples = sorted
        )
    }

    /**
     * Decodes an input stream that may be `.bayride-ghost` JSON, timed `.gpx`, or timed `.fit`.
     */
    fun decodeStream(
        inputStream: InputStream,
        fallbackName: String = "Imported Ghost",
        fileExtension: String? = null
    ): Result<GhostTrack> {
        val bytes = runCatching { inputStream.readBytes() }.getOrElse { return Result.failure(it) }
        return if (!fileExtension.isNullOrBlank()) {
            importGhost(bytes, fileExtension = fileExtension, fallbackName = fallbackName)
        } else {
            decodeBytes(bytes, fallbackName)
        }
    }

    /**
     * Dispatches ghost import based on file extension (`.bayride-ghost`, `.json`, `.gpx`, `.fit`).
     * Matches iOS `GhostFileCodec.importGhost(data:fileExtension:fallbackName:)`.
     */
    fun importGhost(
        bytes: ByteArray,
        fileExtension: String,
        fallbackName: String = "Imported Ghost"
    ): Result<GhostTrack> {
        val ext = fileExtension.lowercase(Locale.US).trim().trimStart('.')
        return when (ext) {
            "bayride-ghost", "json" -> decodeBayRideGhost(bytes)
            "gpx" -> ByteArrayInputStream(bytes).use { parseTimedGpx(it, fallbackName) }
            "fit" -> decodeTimedFit(bytes, fallbackName)
            else -> {
                decodeBayRideGhost(bytes).recoverCatching {
                    throw GhostCodecException.InvalidFormat("Unsupported extension '.$ext'.")
                }
            }
        }
    }

    fun decodeBytes(bytes: ByteArray, fallbackName: String = "Imported Ghost"): Result<GhostTrack> {
        if (bytes.size >= 14 && bytes[8] == '.'.code.toByte() && bytes[9] == 'F'.code.toByte() &&
            bytes[10] == 'I'.code.toByte() && bytes[11] == 'T'.code.toByte()
        ) {
            return decodeTimedFit(bytes, fallbackName)
        }
        val trimmed = bytes.toString(Charsets.UTF_8).trimStart()
        return if (trimmed.startsWith("{")) {
            decodeBayRideGhost(trimmed)
        } else if (trimmed.startsWith("<")) {
            ByteArrayInputStream(bytes).use { parseTimedGpx(it, fallbackName) }
        } else {
            Result.failure(
                GhostCodecException.InvalidFormat(
                    "Unrecognized ghost file. Choose a .bayride-ghost, .json, timed .gpx, or .fit file."
                )
            )
        }
    }

    /**
     * Decodes a timed binary Garmin `.FIT` file into an imported [GhostTrack].
     * Matches iOS `GhostFileCodec.decodeTimedFIT(data:fallbackName:)`.
     */
    fun decodeTimedFit(
        bytes: ByteArray,
        fallbackName: String = "Imported FIT Ghost"
    ): Result<GhostTrack> = runCatching {
        if (bytes.size < 14) {
            throw GhostCodecException.InvalidFormat("FIT ghost file is too short.")
        }
        val headerSize = bytes[0].toInt() and 0xFF
        if ((headerSize != 12 && headerSize != 14) || headerSize + 2 > bytes.size) {
            throw GhostCodecException.InvalidFormat("Invalid FIT header size.")
        }
        val sig = ".FIT".toByteArray(Charsets.US_ASCII)
        for (i in 0..3) {
            if (bytes[8 + i] != sig[i]) {
                throw GhostCodecException.InvalidFormat("Missing .FIT signature.")
            }
        }
        val dataSizeLong = FitFileDecoder.readUInt32(bytes, offset = 4, bigEndian = false)
        if (dataSizeLong > Int.MAX_VALUE.toLong()) {
            throw GhostCodecException.InvalidFormat("Truncated FIT payload.")
        }
        val dataSize = dataSizeLong.toInt()
        val payloadEnd = headerSize + dataSize
        if (dataSize < 0 || payloadEnd + 2 > bytes.size) {
            throw GhostCodecException.InvalidFormat("Truncated FIT payload.")
        }
        val expectedCrc = FitFileEncoder.crc16(bytes, start = 0, end = payloadEnd)
        val actualCrc = FitFileDecoder.readUInt16(bytes, offset = payloadEnd, bigEndian = false)
        if (actualCrc != expectedCrc) {
            throw GhostCodecException.InvalidFormat("FIT CRC mismatch.")
        }

        data class FieldSpec(val num: Int, val size: Int)
        data class DefSpec(val global: Int, val isBigEndian: Boolean, val fields: List<FieldSpec>, val devBytes: Int)
        data class RawRecord(
            val timestamp: Long,
            val distance: Double?,
            val speed: Double?,
            val power: Int?,
            val elevation: Double,
            val lat: Double?,
            val lon: Double?
        )

        val defs = HashMap<Int, DefSpec>()
        val records = mutableListOf<RawRecord>()
        var courseName: String? = null
        var offset = headerSize

        while (offset < payloadEnd) {
            val header = bytes[offset].toInt() and 0xFF
            offset += 1
            val isCompressed = (header and 0x80) != 0
            val isDefinition = !isCompressed && ((header and 0x40) != 0)

            if (isDefinition) {
                val hasDev = (header and 0x20) != 0
                val local = header and 0x0F
                if (offset + 5 > payloadEnd) {
                    throw GhostCodecException.InvalidFormat("Truncated FIT definition.")
                }
                offset += 1 // reserved
                val isBigEndian = (bytes[offset].toInt() and 0xFF) == 1
                offset += 1
                val global = FitFileDecoder.readUInt16(bytes, offset, isBigEndian)
                offset += 2
                val fieldCount = bytes[offset].toInt() and 0xFF
                offset += 1
                if (offset + fieldCount * 3 > payloadEnd) {
                    throw GhostCodecException.InvalidFormat("Truncated FIT field definitions.")
                }
                val fields = ArrayList<FieldSpec>(fieldCount)
                repeat(fieldCount) {
                    fields.add(
                        FieldSpec(
                            num = bytes[offset].toInt() and 0xFF,
                            size = bytes[offset + 1].toInt() and 0xFF
                        )
                    )
                    offset += 3
                }
                var devBytes = 0
                if (hasDev) {
                    if (offset + 1 > payloadEnd) {
                        throw GhostCodecException.InvalidFormat("Truncated FIT developer field count.")
                    }
                    val devCount = bytes[offset].toInt() and 0xFF
                    offset += 1
                    if (offset + devCount * 3 > payloadEnd) {
                        throw GhostCodecException.InvalidFormat("Truncated FIT developer field definitions.")
                    }
                    repeat(devCount) {
                        devBytes += bytes[offset + 1].toInt() and 0xFF
                        offset += 3
                    }
                }
                defs[local] = DefSpec(global, isBigEndian, fields, devBytes)
            } else {
                val local = if (isCompressed) (header ushr 5) and 0x03 else header and 0x0F
                val def = defs[local]
                    ?: throw GhostCodecException.InvalidFormat("Missing definition for local message $local.")
                val size = def.fields.sumOf { it.size } + def.devBytes
                if (offset + size > payloadEnd) {
                    throw GhostCodecException.InvalidFormat("Truncated FIT data message.")
                }
                val ranges = HashMap<Int, IntRange>(def.fields.size)
                for (f in def.fields) {
                    ranges[f.num] = offset until (offset + f.size)
                    offset += f.size
                }
                offset += def.devBytes

                if (def.global == 31) {
                    ranges[5]?.takeIf { !it.isEmpty() }?.let {
                        val s = FitFileDecoder.decodeFitString(bytes, it)
                        if (s.isNotEmpty()) courseName = s
                    }
                } else if (def.global == 20) {
                    val tsRange = ranges[253]
                    if (tsRange != null && tsRange.count() >= 4) {
                        val ts = FitFileDecoder.readUInt32(bytes, tsRange.first, def.isBigEndian)
                        if (ts == 0xFFFF_FFFFL) continue

                        var dist: Double? = null
                        ranges[5]?.takeIf { it.count() >= 4 }?.let {
                            val raw = FitFileDecoder.readUInt32(bytes, it.first, def.isBigEndian)
                            if (raw != 0xFFFF_FFFFL) dist = raw.toDouble() / 100.0
                        }
                        var speed: Double? = null
                        val rEnhSpd = ranges[73]
                        val rSpd = ranges[6]
                        if (rEnhSpd != null && rEnhSpd.count() >= 4) {
                            val raw = FitFileDecoder.readUInt32(bytes, rEnhSpd.first, def.isBigEndian)
                            if (raw != 0xFFFF_FFFFL) speed = raw.toDouble() / 1000.0
                        } else if (rSpd != null && rSpd.count() >= 2) {
                            val raw = FitFileDecoder.readUInt16(bytes, rSpd.first, def.isBigEndian)
                            if (raw != 0xFFFF) speed = raw.toDouble() / 1000.0
                        }
                        var power: Int? = null
                        ranges[7]?.takeIf { it.count() >= 2 }?.let {
                            val raw = FitFileDecoder.readUInt16(bytes, it.first, def.isBigEndian)
                            if (raw != 0xFFFF) power = raw
                        }
                        var elev = 0.0
                        val rEnhAlt = ranges[78]
                        val rAlt = ranges[2]
                        if (rEnhAlt != null && rEnhAlt.count() >= 4) {
                            val raw = FitFileDecoder.readUInt32(bytes, rEnhAlt.first, def.isBigEndian)
                            if (raw != 0xFFFF_FFFFL) elev = raw.toDouble() / 5.0 - 500.0
                        } else if (rAlt != null && rAlt.count() >= 2) {
                            val raw = FitFileDecoder.readUInt16(bytes, rAlt.first, def.isBigEndian)
                            if (raw != 0xFFFF) elev = raw.toDouble() / 5.0 - 500.0
                        }
                        var lat: Double? = null
                        var lon: Double? = null
                        ranges[0]?.takeIf { it.count() >= 4 }?.let {
                            val raw = FitFileDecoder.readInt32(bytes, it.first, def.isBigEndian)
                            if (raw != Int.MAX_VALUE && raw != Int.MIN_VALUE) {
                                lat = raw.toDouble() * 180.0 / 2_147_483_648.0
                            }
                        }
                        ranges[1]?.takeIf { it.count() >= 4 }?.let {
                            val raw = FitFileDecoder.readInt32(bytes, it.first, def.isBigEndian)
                            if (raw != Int.MAX_VALUE && raw != Int.MIN_VALUE) {
                                lon = raw.toDouble() * 180.0 / 2_147_483_648.0
                            }
                        }
                        records.add(RawRecord(ts, dist, speed, power, elev, lat, lon))
                    }
                }
            }
        }

        if (records.size < 2) {
            throw GhostCodecException.InvalidFormat("FIT ghost file must contain at least 2 timestamped records.")
        }

        val startTS = records[0].timestamp
        val samples = ArrayList<GhostSample>(records.size)
        var cumulativeDist = 0.0
        var powerSum = 0L
        var powerCount = 0

        for (i in records.indices) {
            val rec = records[i]
            val elapsed = if (rec.timestamp >= startTS) (rec.timestamp - startTS).toDouble() else 0.0
            val dist = when {
                rec.distance != null -> {
                    cumulativeDist = max(cumulativeDist, rec.distance)
                    cumulativeDist
                }
                i > 0 && records[i - 1].lat != null && records[i - 1].lon != null &&
                    rec.lat != null && rec.lon != null -> {
                    cumulativeDist += RouteEngine.haversineMeters(
                        records[i - 1].lat!!, records[i - 1].lon!!, rec.lat, rec.lon
                    )
                    cumulativeDist
                }
                else -> cumulativeDist
            }
            val speed = when {
                rec.speed != null -> rec.speed
                samples.isNotEmpty() && elapsed > samples.last().elapsedSeconds ->
                    max(0.0, (dist - samples.last().distanceMeters) / (elapsed - samples.last().elapsedSeconds))
                else -> 0.0
            }
            if (rec.power != null) {
                powerSum += rec.power.toLong()
                powerCount += 1
            }
            samples.add(
                GhostSample(
                    distanceMeters = dist,
                    elapsedSeconds = elapsed,
                    powerWatts = rec.power,
                    speedMPS = speed,
                    elevationMeters = rec.elevation
                )
            )
        }

        val last = samples.last()
        if (last.elapsedSeconds <= 0.0) {
            throw GhostCodecException.InvalidFormat("FIT ghost file lacks valid timing progression.")
        }

        val startMillis = (startTS + FitFileEncoder.GARMIN_EPOCH_OFFSET) * 1000L
        val avgWatts = if (powerCount > 0) (powerSum.toDouble() / powerCount).roundToInt() else null

        GhostTrack(
            id = "fit-ghost-${UUID.randomUUID().toString().take(8).lowercase(Locale.US)}",
            name = courseName ?: fallbackName,
            source = GhostSource.ImportedFile,
            createdAt = Instant.ofEpochMilli(startMillis).toString(),
            totalDistanceMeters = cumulativeDist,
            totalElapsedSeconds = last.elapsedSeconds,
            averagePowerWatts = avgWatts,
            samples = samples
        )
    }

    /**
     * Parses a timed `.gpx` track (with `<time>` elements on `<trkpt>`) into a [GhostTrack].
     */
    fun parseTimedGpx(inputStream: InputStream, fallbackName: String = "Imported GPX Ghost"): Result<GhostTrack> {
        return runCatching {
            val handler = TimedGpxHandler()
            val factory = SAXParserFactory.newInstance()
            factory.isNamespaceAware = false
            runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            factory.newSAXParser().parse(inputStream, handler)

            val raw = handler.points
            if (raw.size < 2) {
                throw GhostCodecException.InvalidFormat("GPX file must contain at least 2 track points.")
            }
            val timed = raw.filter { it.epochMillis != null }
            if (timed.size < 2) {
                throw GhostCodecException.InvalidFormat("GPX file does not contain timestamps required for a ghost.")
            }

            val startMillis = timed.first().epochMillis!!
            var cumulativeDist = 0.0
            val samples = ArrayList<GhostSample>(timed.size)
            for (i in timed.indices) {
                val p = timed[i]
                val tSec = max(0.0, (p.epochMillis!! - startMillis) / 1000.0)
                var speed = 0.0
                if (i > 0) {
                    val prev = timed[i - 1]
                    val segDist = RouteEngine.haversineMeters(
                        prev.lat,
                        prev.lon,
                        p.lat,
                        p.lon
                    )
                    cumulativeDist += segDist
                    val dt = (p.epochMillis - prev.epochMillis!!) / 1000.0
                    if (dt > 0.05) {
                        speed = (segDist / dt).coerceIn(0.0, 35.0)
                    }
                }
                samples.add(
                    GhostSample(
                        distanceMeters = cumulativeDist,
                        elapsedSeconds = tSec,
                        powerWatts = p.powerWatts,
                        speedMPS = speed,
                        elevationMeters = p.ele ?: 0.0
                    )
                )
            }
            val powerVals = samples.mapNotNull { it.powerWatts }
            val avgPower = if (powerVals.isEmpty()) null else powerVals.average().roundToInt()
            val cleanName = handler.trackName?.takeIf { it.isNotBlank() } ?: fallbackName
            GhostTrack(
                name = cleanName,
                source = GhostSource.ImportedFile,
                createdAt = Instant.ofEpochMilli(startMillis).toString(),
                totalDistanceMeters = cumulativeDist,
                totalElapsedSeconds = samples.last().elapsedSeconds,
                averagePowerWatts = avgPower,
                samples = samples
            )
        }
    }

    private data class RawTimedPoint(
        val lat: Double,
        val lon: Double,
        val ele: Double?,
        val epochMillis: Long?,
        val powerWatts: Int?
    )

    private class TimedGpxHandler : DefaultHandler() {
        var trackName: String? = null
        val points = mutableListOf<RawTimedPoint>()

        private val text = StringBuilder()
        private var inTrkPt = false
        private var lat: Double? = null
        private var lon: Double? = null
        private var ele: Double? = null
        private var timeMillis: Long? = null
        private var power: Int? = null

        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
            val tag = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).lowercase(Locale.US)
            text.setLength(0)
            if (tag == "trkpt" || tag == "rtept") {
                inTrkPt = true
                lat = attributes?.getValue("lat")?.trim()?.toDoubleOrNull()
                lon = attributes?.getValue("lon")?.trim()?.toDoubleOrNull()
                ele = null
                timeMillis = null
                power = null
            }
        }

        override fun characters(ch: CharArray?, start: Int, length: Int) {
            if (ch != null && length > 0) {
                text.append(ch, start, length)
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val tag = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).lowercase(Locale.US)
            val v = text.toString().trim()
            if (tag == "name" && !inTrkPt && trackName == null && v.isNotEmpty()) {
                trackName = v
            } else if (inTrkPt && tag == "ele") {
                ele = v.toDoubleOrNull()
            } else if (inTrkPt && tag == "time") {
                timeMillis = parseIsoEpochMillis(v)
            } else if (inTrkPt && (tag == "power" || tag.endsWith(":power") || tag == "watts")) {
                power = v.toDoubleOrNull()?.roundToInt()
            } else if (tag == "trkpt" || tag == "rtept") {
                val la = lat
                val lo = lon
                if (la != null && lo != null) {
                    points.add(RawTimedPoint(la, lo, ele, timeMillis, power))
                }
                inTrkPt = false
                lat = null
                lon = null
                ele = null
                timeMillis = null
                power = null
            }
            text.setLength(0)
        }

        private fun parseIsoEpochMillis(raw: String): Long? =
            runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
    }
}
