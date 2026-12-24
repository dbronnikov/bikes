package com.bayride.app.engine

import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TrailRoute
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import kotlin.math.max

sealed class GpxParserException(message: String) : Exception(message) {
    class InvalidXml(cause: Throwable? = null) :
        GpxParserException("Could not parse the selected GPX file.") {
        init {
            if (cause != null) initCause(cause)
        }
    }

    class TooFewTrackPoints :
        GpxParserException("The GPX file must contain at least 2 track points.")
}

object GpxParser {
    private const val MIN_GRADE_PERCENT = -15.0
    private const val MAX_GRADE_PERCENT = 20.0
    private const val MIN_POINT_SPACING_METERS = 1.0
    private const val ELEVATION_SMOOTH_SIGMA_METERS = 40.0

    private data class RawPoint(
        val latitude: Double,
        val longitude: Double,
        val elevationMeters: Double
    )

    fun parse(
        bytes: ByteArray,
        fallbackName: String = "Custom GPX Route",
        surfaceType: SurfaceType = SurfaceType.pavedSmooth
    ): Result<TrailRoute> = ByteArrayInputStream(bytes).use { stream ->
        parse(inputStream = stream, fallbackName = fallbackName, surfaceType = surfaceType)
    }

    fun parse(
        file: File,
        surfaceType: SurfaceType = SurfaceType.pavedSmooth
    ): Result<TrailRoute> {
        val fallback = file.nameWithoutExtension
            .replace('_', ' ')
            .replace('-', ' ')
        return runCatching {
            file.inputStream().use { stream ->
                parse(inputStream = stream, fallbackName = fallback, surfaceType = surfaceType).getOrThrow()
            }
        }
    }

    fun parse(
        inputStream: InputStream,
        fallbackName: String = "Custom GPX Route",
        surfaceType: SurfaceType = SurfaceType.pavedSmooth
    ): Result<TrailRoute> {
        val handler = GpxSaxHandler()
        return try {
            val factory = SAXParserFactory.newInstance()
            factory.isNamespaceAware = false
            runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            val parser = factory.newSAXParser()
            parser.parse(inputStream, handler)
            Result.success(
                buildRoute(
                    trackName = handler.trackName,
                    rawPoints = handler.rawPoints,
                    fallbackName = fallbackName,
                    surfaceType = surfaceType
                )
            )
        } catch (e: GpxParserException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(GpxParserException.InvalidXml(e))
        }
    }

    private class GpxSaxHandler : DefaultHandler() {
        var trackName: String? = null
            private set
        val rawPoints: MutableList<RawPoint> = mutableListOf()

        private var currentElement: String = ""
        private val currentText = StringBuilder()
        private var currentLat: Double? = null
        private var currentLon: Double? = null
        private var currentEle: Double? = null
        private var inTrackPoint: Boolean = false

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes?
        ) {
            val name = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).lowercase(Locale.US)
            currentElement = name
            currentText.setLength(0)

            if (name == "trkpt" || name == "rtept") {
                inTrackPoint = true
                currentLat = attributes?.getValue("lat")?.trim()?.toDoubleOrNull()
                currentLon = attributes?.getValue("lon")?.trim()?.toDoubleOrNull()
                currentEle = null
            }
        }

        override fun characters(ch: CharArray?, start: Int, length: Int) {
            if (ch != null && length > 0) {
                currentText.append(ch, start, length)
            }
        }

        override fun endElement(uri: String?, localName: String?, qName: String?) {
            val tag = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).lowercase(Locale.US)
            val trimmed = currentText.toString().trim()

            if (tag == "name" && !inTrackPoint && trackName == null && trimmed.isNotEmpty()) {
                trackName = trimmed
            } else if (tag == "ele" && inTrackPoint) {
                currentEle = trimmed.toDoubleOrNull()
            } else if (tag == "trkpt" || tag == "rtept") {
                val lat = currentLat
                val lon = currentLon
                if (lat != null && lon != null) {
                    rawPoints.add(
                        RawPoint(
                            latitude = lat,
                            longitude = lon,
                            elevationMeters = currentEle ?: 0.0
                        )
                    )
                }
                inTrackPoint = false
                currentLat = null
                currentLon = null
                currentEle = null
            }
            currentText.setLength(0)
        }
    }

    private fun buildRoute(
        trackName: String?,
        rawPoints: List<RawPoint>,
        fallbackName: String,
        surfaceType: SurfaceType
    ): TrailRoute {
        if (rawPoints.size < 2) {
            throw GpxParserException.TooFewTrackPoints()
        }

        // Deduplicate consecutive points closer than 1m
        val filtered = ArrayList<RawPoint>(rawPoints.size)
        filtered.add(rawPoints[0])
        for (i in 1 until rawPoints.size) {
            val prev = filtered[filtered.size - 1]
            val curr = rawPoints[i]
            val d = RouteEngine.haversineMeters(
                lat1 = prev.latitude,
                lon1 = prev.longitude,
                lat2 = curr.latitude,
                lon2 = curr.longitude
            )
            if (d >= MIN_POINT_SPACING_METERS) {
                filtered.add(curr)
            }
        }
        if (filtered.size < 2) {
            throw GpxParserException.TooFewTrackPoints()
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
            sigmaMeters = ELEVATION_SMOOTH_SIGMA_METERS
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
                if (deltaElev > 0.0) {
                    totalGain += deltaElev
                } else {
                    totalLoss += abs(deltaElev)
                }
            }

            val ds: Double
            val de: Double
            when (i) {
                0 -> {
                    ds = distances[1] - distances[0]
                    de = smoothedElevs[1] - smoothedElevs[0]
                }
                filtered.size - 1 -> {
                    ds = distances[i] - distances[i - 1]
                    de = smoothedElevs[i] - smoothedElevs[i - 1]
                }
                else -> {
                    ds = distances[i + 1] - distances[i - 1]
                    de = smoothedElevs[i + 1] - smoothedElevs[i - 1]
                }
            }
            val rawGrade = if (ds > 0.5) (de / ds) * 100.0 else 0.0
            val grade = rawGrade.coerceIn(MIN_GRADE_PERCENT, MAX_GRADE_PERCENT)
            maxGrade = max(maxGrade, grade)

            val heading = if (i < filtered.size - 1) {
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

        val totalDist = distances[distances.size - 1]
        val netElev = smoothedElevs[smoothedElevs.size - 1] - smoothedElevs[0]
        val avgGrade = if (totalDist > 0.0) (netElev / totalDist) * 100.0 else 0.0

        val difficulty = when {
            totalGain >= 700.0 || totalDist >= 30_000.0 -> RouteDifficulty.epic
            totalGain >= 350.0 || maxGrade >= 10.0 -> RouteDifficulty.hard
            totalGain >= 150.0 || totalDist >= 12_000.0 -> RouteDifficulty.moderate
            else -> RouteDifficulty.easy
        }

        val cleanName = trackName?.takeIf { it.isNotEmpty() } ?: fallbackName
        val slug = "gpx_" + UUID.randomUUID().toString().take(8).lowercase(Locale.US)

        return TrailRoute(
            id = slug,
            name = cleanName,
            region = "Imported GPX",
            subtitle = String.format(Locale.US, "%.1f km • %.0f m gain", totalDist / 1000.0, totalGain),
            description = "Custom route imported from a GPX file.",
            difficulty = difficulty,
            surfaceType = surfaceType,
            elevationSource = "GPX Track",
            totalDistanceMeters = totalDist,
            totalElevationGainMeters = totalGain,
            totalElevationLossMeters = totalLoss,
            maxGradePercent = if (maxGrade == -100.0) 0.0 else maxGrade,
            averageGradePercent = avgGrade,
            isCustom = true,
            points = points
        )
    }
}
