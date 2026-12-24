package com.bayride.app.integrations

import com.bayride.app.model.DeviceCategory
import com.bayride.app.model.DeviceProtocolKind
import com.bayride.app.model.RecordedDeviceMetadata
import com.bayride.app.model.RideRecord
import com.bayride.app.model.RouteDifficulty
import com.bayride.app.model.RoutePoint
import com.bayride.app.model.SurfaceType
import com.bayride.app.model.TelemetrySample
import com.bayride.app.model.TrailRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class FitFileDecoderTest {

    private fun sampleCourseRoute(): TrailRoute = TrailRoute(
        id = "hawk_hill_src",
        name = "Hawk Hill Loop",
        region = "Marin",
        subtitle = "Test",
        description = "Test route",
        difficulty = RouteDifficulty.moderate,
        surfaceType = SurfaceType.pavedSmooth,
        totalDistanceMeters = 1200.0,
        totalElevationGainMeters = 90.0,
        totalElevationLossMeters = 10.0,
        maxGradePercent = 8.0,
        averageGradePercent = 6.7,
        points = listOf(
            RoutePoint(37.8324, -122.4800, 80.0, 0.0, 6.0, 250.0),
            RoutePoint(37.8310, -122.4845, 125.0, 600.0, 7.5, 252.0),
            RoutePoint(37.8295, -122.4892, 170.0, 1200.0, 8.0, 260.0)
        )
    )

    @Test
    fun roundTripCourseEncodeAndDecode() {
        val route = sampleCourseRoute()
        val fitBytes = FitFileEncoder.encodeCourse(route)

        val meta = FitFileDecoder.inspectMetadata(fitBytes).getOrThrow()
        assertEquals(6, meta.fileType) // course
        assertEquals(255, meta.manufacturerId)
        assertEquals(1, meta.productId)
        assertEquals("Hawk Hill Loop", meta.courseName)
        assertEquals(3, meta.recordCount)
        assertEquals(0, meta.deviceInfoCount)

        val decoded = FitFileDecoder.parseRoute(fitBytes, fallbackName = "Fallback").getOrThrow()
        assertEquals("Hawk Hill Loop", decoded.name)
        assertTrue(decoded.isCustom)
        assertEquals("FIT Course", decoded.elevationSource)
        assertEquals(3, decoded.points.size)
        assertEquals(route.points[0].latitude, decoded.points[0].latitude, 0.0005)
        assertEquals(route.points[0].longitude, decoded.points[0].longitude, 0.0005)
        assertTrue(decoded.totalDistanceMeters > 500.0)
    }

    @Test
    fun inspectMetadataCountsDeviceInfoMessages() {
        val startMillis = 1_750_000_000_000L
        val ride = RideRecord(
            id = UUID.randomUUID().toString(),
            routeId = "hawk_hill",
            routeName = "Hawk Hill",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 10_000L,
            elapsedSeconds = 10.0,
            movingSeconds = 10.0,
            totalDistanceMeters = 120.0,
            totalElevationGainMeters = 15.0,
            totalElevationLossMeters = 0.0,
            averagePowerWatts = 250,
            maxPowerWatts = 280,
            normalizedPowerWatts = 255,
            averageCadenceRPM = 86.0,
            maxCadenceRPM = 90.0,
            averageHeartRateBPM = 155,
            maxHeartRateBPM = 162,
            averageSpeedMPS = 6.0,
            maxSpeedMPS = 7.0,
            totalCalories = 4.0,
            intensityFactor = 1.0,
            tss = 0.4,
            samples = listOf(
                TelemetrySample(
                    timestampEpochMillis = startMillis,
                    elapsedSeconds = 0.0,
                    latitude = 37.8324,
                    longitude = -122.4800,
                    elevationMeters = 80.0,
                    distanceMeters = 0.0,
                    speedMetersPerSecond = 6.0,
                    powerWatts = 250,
                    cadenceRPM = 86.0,
                    heartRateBPM = 155,
                    gradePercent = 6.0,
                    commandedTiltPercent = 6.0,
                    caloriesAccumulated = 0.0
                ),
                TelemetrySample(
                    timestampEpochMillis = startMillis + 10_000L,
                    elapsedSeconds = 10.0,
                    latitude = 37.8315,
                    longitude = -122.4812,
                    elevationMeters = 95.0,
                    distanceMeters = 120.0,
                    speedMetersPerSecond = 6.0,
                    powerWatts = 260,
                    cadenceRPM = 88.0,
                    heartRateBPM = 160,
                    gradePercent = 7.0,
                    commandedTiltPercent = 7.0,
                    caloriesAccumulated = 4.0
                )
            ),
            connectedDevices = listOf(
                RecordedDeviceMetadata(
                    id = "dev-1",
                    name = "Tacx NEO 2T",
                    category = DeviceCategory.smartTrainer,
                    protocolUsed = DeviceProtocolKind.ftms,
                    manufacturer = "Garmin Tacx",
                    model = "NEO 2T",
                    firmwareVersion = "2.10",
                    batteryPercent = null,
                    fitManufacturerID = 89
                ),
                RecordedDeviceMetadata(
                    id = "dev-2",
                    name = "Polar H10",
                    category = DeviceCategory.heartRateMonitor,
                    protocolUsed = DeviceProtocolKind.hrm,
                    manufacturer = "Polar",
                    model = "H10",
                    firmwareVersion = "3.2",
                    batteryPercent = 90,
                    fitManufacturerID = 123
                )
            )
        )

        val bytes = FitFileEncoder.encode(ride)
        val summary = FitFileDecoder.inspectMetadata(bytes).getOrThrow()
        assertEquals(4, summary.fileType) // activity
        assertEquals(2, summary.recordCount)
        assertEquals(2, summary.deviceInfoCount)
        assertEquals(2, summary.sport) // cycling
        assertEquals(58, summary.subSport) // virtual_activity
        assertEquals(120.0, summary.totalDistanceMeters ?: 0.0, 0.1)
        assertEquals(15.0, summary.totalAscentMeters ?: 0.0, 0.1)
    }

    @Test
    fun rejectsCorruptCrcInvalidSignatureAndTruncatedData() {
        val valid = FitFileEncoder.encodeCourse(sampleCourseRoute())

        val badCrc = valid.copyOf()
        badCrc[badCrc.lastIndex] = (badCrc[badCrc.lastIndex].toInt() xor 0xFF).toByte()
        assertTrue(FitFileDecoder.parseRoute(badCrc).exceptionOrNull() is FitDecoderException.CrcMismatch)

        val badSig = valid.copyOf()
        badSig[8] = 'X'.code.toByte()
        assertTrue(FitFileDecoder.parseRoute(badSig).exceptionOrNull() is FitDecoderException.InvalidSignature)

        val badHeader = valid.copyOf()
        badHeader[0] = 10
        assertTrue(FitFileDecoder.parseRoute(badHeader).exceptionOrNull() is FitDecoderException.InvalidHeader)

        val truncated = valid.copyOfRange(0, 8)
        assertTrue(FitFileDecoder.parseRoute(truncated).exceptionOrNull() is FitDecoderException.TooShort)
    }

    @Test
    fun rejectsCourseWithFewerThanTwoTrackPoints() {
        val singlePt = TrailRoute(
            id = "one_pt",
            name = "Single Point",
            region = "Test",
            subtitle = "Test",
            description = "Test",
            difficulty = RouteDifficulty.easy,
            surfaceType = SurfaceType.pavedSmooth,
            totalDistanceMeters = 0.0,
            totalElevationGainMeters = 0.0,
            totalElevationLossMeters = 0.0,
            maxGradePercent = 0.0,
            averageGradePercent = 0.0,
            points = listOf(RoutePoint(37.8324, -122.4800, 80.0, 0.0, 0.0, 0.0))
        )
        val bytes = FitFileEncoder.encodeCourse(singlePt)
        val err = FitFileDecoder.parseRoute(bytes).exceptionOrNull()
        assertTrue(err is FitDecoderException.TooFewTrackPoints)
    }
}
