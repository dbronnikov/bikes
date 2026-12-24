package com.bayride.app.integrations

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseRoute
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Power
import androidx.health.connect.client.units.Velocity
import com.bayride.app.contracts.HealthConnectClientService
import com.bayride.app.contracts.HealthUiState
import com.bayride.app.model.RideRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Android Health Connect service implementing [HealthConnectClientService].
 * Equivalent to iOS `HealthKitService.swift`.
 */
class HealthConnectService(
    private val context: Context
) : HealthConnectClientService {

    private val appContext = context.applicationContext

    private val _state = MutableStateFlow(HealthUiState())
    override val state: StateFlow<HealthUiState> = _state.asStateFlow()

    override val requiredPermissions: Set<String> = setOf(
        HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.PERMISSION_WRITE_EXERCISE_ROUTE,
        HealthPermission.getWritePermission(PowerRecord::class),
        HealthPermission.getReadPermission(PowerRecord::class),
        HealthPermission.getWritePermission(SpeedRecord::class),
        HealthPermission.getWritePermission(DistanceRecord::class),
        HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
        HealthPermission.getWritePermission(ElevationGainedRecord::class)
    )

    private var client: HealthConnectClient? = null

    init {
        refreshStatus()
    }

    override fun refreshStatus() {
        val status = runCatching { HealthConnectClient.getSdkStatus(appContext) }
            .getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)

        when (status) {
            HealthConnectClient.SDK_AVAILABLE -> {
                client = runCatching { HealthConnectClient.getOrCreate(appContext) }.getOrNull()
                val ok = client != null
                _state.value = _state.value.copy(
                    isAvailable = ok,
                    needsInstall = false,
                    statusMessage = if (ok) {
                        if (_state.value.isAuthorized) "Ready to save workouts" else "Tap to enable Health Connect"
                    } else {
                        "Health Connect unavailable"
                    }
                )
            }

            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                client = null
                _state.value = HealthUiState(
                    isAvailable = false,
                    isAuthorized = false,
                    needsInstall = true,
                    statusMessage = "Install or update Health Connect"
                )
            }

            else -> {
                client = null
                _state.value = HealthUiState(
                    isAvailable = false,
                    isAuthorized = false,
                    needsInstall = false,
                    statusMessage = "Health Connect unavailable on this device"
                )
            }
        }
    }

    override suspend fun hasAllPermissions(): Boolean {
        val hc = ensureClient() ?: return false
        return try {
            val granted = hc.permissionController.getGrantedPermissions()
            val allGranted = granted.containsAll(requiredPermissions)
            _state.value = _state.value.copy(
                isAvailable = true,
                isAuthorized = allGranted,
                needsInstall = false,
                statusMessage = if (allGranted) "Ready to save workouts" else "Tap to grant Health Connect permissions"
            )
            allGranted
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to query Health Connect permissions", t)
            _state.value = _state.value.copy(isAuthorized = false, statusMessage = "Permission check failed")
            false
        }
    }

    override suspend fun fetchLatestFTP(): Int? = fetchEstimatedFtp()

    /**
     * Queries recent [PowerRecord] samples from the last 90 days and estimates FTP as 95%
     * of the best rolling 20-minute average power, or `null` if insufficient data exists.
     */
    suspend fun fetchEstimatedFtp(): Int? {
        val hc = ensureClient() ?: return null
        return try {
            val end = Instant.now()
            val start = end.minus(90, ChronoUnit.DAYS)
            val request = ReadRecordsRequest(
                recordType = PowerRecord::class,
                timeRangeFilter = TimeRangeFilter.between(start, end)
            )
            val response = hc.readRecords(request)
            val points = response.records
                .flatMap { it.samples }
                .map { it.time.epochSecond to it.power.inWatts }
                .filter { it.second > 0.0 }
                .sortedBy { it.first }

            if (points.size < 60) return null

            val windowSeconds = 20 * 60L
            var left = 0
            var runningSum = 0.0
            var bestAvg = 0.0

            for (right in points.indices) {
                val (rightTs, rightWatts) = points[right]
                runningSum += rightWatts
                while (left < right && rightTs - points[left].first > windowSeconds) {
                    runningSum -= points[left].second
                    left++
                }
                val span = rightTs - points[left].first
                val count = right - left + 1
                if (span >= windowSeconds - 60L && count >= 60) {
                    val avg = runningSum / count
                    if (avg > bestAvg) {
                        bestAvg = avg
                    }
                }
            }

            if (bestAvg <= 0.0) null else (bestAvg * 0.95).roundToInt().takeIf { it > 0 }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to read PowerRecord for FTP estimate", t)
            null
        }
    }

    override suspend fun saveRide(ride: RideRecord, includeRoute: Boolean): Result<String> {
        val hc = ensureClient()
            ?: return Result.failure(IllegalStateException(_state.value.statusMessage))

        val startInstant = Instant.ofEpochMilli(ride.startEpochMillis)
        val rawEndInstant = Instant.ofEpochMilli(ride.endEpochMillis)
        val endInstant = if (rawEndInstant.isAfter(startInstant)) {
            rawEndInstant
        } else {
            startInstant.plusMillis(max(1_000L, (ride.elapsedSeconds * 1000.0).toLong()))
        }
        val zoneOffset: ZoneOffset = ZoneId.systemDefault().rules.getOffset(startInstant)

        val notes = buildString {
            append("Route: ${ride.routeName}")
            ride.workoutName?.let { append(" • Workout: $it") }
            append(" • NP ${ride.normalizedPowerWatts}W • TSS ${ride.tss.roundToInt()}")
        }

        val routeLocations: List<ExerciseRoute.Location> =
            if (includeRoute && ride.samples.size >= 2) {
                ride.samples
                    .sortedBy { it.timestampEpochMillis }
                    .map { s ->
                        val t = Instant.ofEpochMilli(s.timestampEpochMillis)
                            .coerceIn(startInstant, endInstant)
                        ExerciseRoute.Location(
                            time = t,
                            latitude = s.latitude.coerceIn(-90.0, 90.0),
                            longitude = s.longitude.coerceIn(-180.0, 180.0),
                            horizontalAccuracy = Length.meters(5.0),
                            verticalAccuracy = Length.meters(5.0),
                            altitude = Length.meters(s.elevationMeters)
                        )
                    }
            } else {
                emptyList()
            }

        val metadata = Metadata.manualEntry(clientRecordId = "bayride-${ride.id}")

        val sessionWithRoute = ExerciseSessionRecord(
            startTime = startInstant,
            startZoneOffset = zoneOffset,
            endTime = endInstant,
            endZoneOffset = zoneOffset,
            metadata = metadata,
            exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY,
            title = "BayRide: ${ride.routeName}",
            notes = notes,
            exerciseRoute = if (routeLocations.size >= 2) ExerciseRoute(routeLocations) else null
        )

        var routeAttached = routeLocations.size >= 2
        val sessionId = try {
            val response = hc.insertRecords(listOf(sessionWithRoute))
            response.recordIdsList.firstOrNull() ?: "bayride-${ride.id}"
        } catch (ce: CancellationException) {
            throw ce
        } catch (sec: SecurityException) {
            if (routeLocations.size >= 2) {
                routeAttached = false
                try {
                    val sessionNoRoute = ExerciseSessionRecord(
                        startTime = startInstant,
                        startZoneOffset = zoneOffset,
                        endTime = endInstant,
                        endZoneOffset = zoneOffset,
                        metadata = metadata,
                        exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY,
                        title = "BayRide: ${ride.routeName}",
                        notes = notes
                    )
                    val response = hc.insertRecords(listOf(sessionNoRoute))
                    response.recordIdsList.firstOrNull() ?: "bayride-${ride.id}"
                } catch (ce: CancellationException) {
                    throw ce
                } catch (inner: Throwable) {
                    val msg = inner.message ?: "Permission denied for Health Connect"
                    _state.value = _state.value.copy(statusMessage = msg)
                    return Result.failure(inner)
                }
            } else {
                val msg = sec.message ?: "Permission denied for Health Connect"
                _state.value = _state.value.copy(statusMessage = msg)
                return Result.failure(sec)
            }
        } catch (t: Throwable) {
            val msg = t.message ?: "Failed to save Health Connect session"
            _state.value = _state.value.copy(statusMessage = msg)
            return Result.failure(t)
        }

        // Insert metric records in safe, fault-tolerant batches
        val metricWarnings = mutableListOf<String>()
        val sortedSamples = ride.samples.sortedBy { it.timestampEpochMillis }

        if (sortedSamples.isNotEmpty()) {
            // PowerRecord
            insertBatched(
                hc = hc,
                label = "power",
                warnings = metricWarnings,
                records = buildPowerRecords(sortedSamples, startInstant, endInstant, zoneOffset, ride.id)
            )
            // CyclingPedalingCadenceRecord
            insertBatched(
                hc = hc,
                label = "cadence",
                warnings = metricWarnings,
                records = buildCadenceRecords(sortedSamples, startInstant, endInstant, zoneOffset, ride.id)
            )
            // SpeedRecord
            insertBatched(
                hc = hc,
                label = "speed",
                warnings = metricWarnings,
                records = buildSpeedRecords(sortedSamples, startInstant, endInstant, zoneOffset, ride.id)
            )
            // HeartRateRecord
            val hrRecords = buildHeartRateRecords(sortedSamples, startInstant, endInstant, zoneOffset, ride.id)
            if (hrRecords.isNotEmpty()) {
                insertBatched(hc = hc, label = "heart rate", warnings = metricWarnings, records = hrRecords)
            }
        }

        // Summary DistanceRecord
        if (ride.totalDistanceMeters > 0.0) {
            insertBatched(
                hc = hc,
                label = "distance",
                warnings = metricWarnings,
                records = listOf(
                    DistanceRecord(
                        startTime = startInstant,
                        startZoneOffset = zoneOffset,
                        endTime = endInstant,
                        endZoneOffset = zoneOffset,
                        distance = Length.meters(ride.totalDistanceMeters),
                        metadata = Metadata.manualEntry(clientRecordId = "bayride-${ride.id}-dist")
                    )
                )
            )
        }

        // Summary ActiveCaloriesBurnedRecord & TotalCaloriesBurnedRecord
        if (ride.totalCalories > 0.0) {
            insertBatched(
                hc = hc,
                label = "active calories",
                warnings = metricWarnings,
                records = listOf(
                    ActiveCaloriesBurnedRecord(
                        startTime = startInstant,
                        startZoneOffset = zoneOffset,
                        endTime = endInstant,
                        endZoneOffset = zoneOffset,
                        energy = Energy.kilocalories(ride.totalCalories),
                        metadata = Metadata.manualEntry(clientRecordId = "bayride-${ride.id}-active-kcal")
                    )
                )
            )
            insertBatched(
                hc = hc,
                label = "total calories",
                warnings = metricWarnings,
                records = listOf(
                    TotalCaloriesBurnedRecord(
                        startTime = startInstant,
                        startZoneOffset = zoneOffset,
                        endTime = endInstant,
                        endZoneOffset = zoneOffset,
                        energy = Energy.kilocalories(ride.totalCalories),
                        metadata = Metadata.manualEntry(clientRecordId = "bayride-${ride.id}-total-kcal")
                    )
                )
            )
        }

        // Summary ElevationGainedRecord
        if (ride.totalElevationGainMeters > 0.0) {
            insertBatched(
                hc = hc,
                label = "elevation",
                warnings = metricWarnings,
                records = listOf(
                    ElevationGainedRecord(
                        startTime = startInstant,
                        startZoneOffset = zoneOffset,
                        endTime = endInstant,
                        endZoneOffset = zoneOffset,
                        elevation = Length.meters(ride.totalElevationGainMeters),
                        metadata = Metadata.manualEntry(clientRecordId = "bayride-${ride.id}-elev")
                    )
                )
            )
        }

        val statusMsg = buildString {
            append("Saved \"${ride.routeName}\"")
            if (includeRoute && ride.samples.size >= 2 && !routeAttached) {
                append(" (route omitted)")
            }
            if (metricWarnings.isNotEmpty()) {
                append(" • skipped: ${metricWarnings.joinToString(", ")}")
            }
        }
        _state.value = _state.value.copy(isAuthorized = true, statusMessage = statusMsg)
        return Result.success(sessionId)
    }

    private suspend fun insertBatched(
        hc: HealthConnectClient,
        label: String,
        warnings: MutableList<String>,
        records: List<Record>
    ) {
        if (records.isEmpty()) return
        try {
            records.chunked(BATCH_SIZE).forEach { chunk ->
                hc.insertRecords(chunk)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "Skipping $label record insert in Health Connect", t)
            warnings.add(label)
        }
    }

    private fun buildPowerRecords(
        samples: List<com.bayride.app.model.TelemetrySample>,
        sessionStart: Instant,
        sessionEnd: Instant,
        zoneOffset: ZoneOffset,
        rideId: String
    ): List<PowerRecord> {
        return samples.chunked(SERIES_CHUNK_SIZE).mapIndexedNotNull { idx, chunk ->
            val powerSamples = chunk.map { s ->
                PowerRecord.Sample(
                    time = Instant.ofEpochMilli(s.timestampEpochMillis).coerceIn(sessionStart, sessionEnd),
                    power = Power.watts(max(0, s.powerWatts).toDouble())
                )
            }
            if (powerSamples.isEmpty()) return@mapIndexedNotNull null
            val first = powerSamples.first().time
            val last = powerSamples.last().time.let { if (it.isAfter(first)) it else first.plusMillis(1) }
            PowerRecord(
                startTime = first,
                startZoneOffset = zoneOffset,
                endTime = last,
                endZoneOffset = zoneOffset,
                samples = powerSamples,
                metadata = Metadata.manualEntry(clientRecordId = "bayride-$rideId-pwr-$idx")
            )
        }
    }

    private fun buildCadenceRecords(
        samples: List<com.bayride.app.model.TelemetrySample>,
        sessionStart: Instant,
        sessionEnd: Instant,
        zoneOffset: ZoneOffset,
        rideId: String
    ): List<CyclingPedalingCadenceRecord> {
        return samples.chunked(SERIES_CHUNK_SIZE).mapIndexedNotNull { idx, chunk ->
            val cadSamples = chunk.map { s ->
                CyclingPedalingCadenceRecord.Sample(
                    time = Instant.ofEpochMilli(s.timestampEpochMillis).coerceIn(sessionStart, sessionEnd),
                    revolutionsPerMinute = max(0.0, s.cadenceRPM)
                )
            }
            if (cadSamples.isEmpty()) return@mapIndexedNotNull null
            val first = cadSamples.first().time
            val last = cadSamples.last().time.let { if (it.isAfter(first)) it else first.plusMillis(1) }
            CyclingPedalingCadenceRecord(
                startTime = first,
                startZoneOffset = zoneOffset,
                endTime = last,
                endZoneOffset = zoneOffset,
                samples = cadSamples,
                metadata = Metadata.manualEntry(clientRecordId = "bayride-$rideId-cad-$idx")
            )
        }
    }

    private fun buildSpeedRecords(
        samples: List<com.bayride.app.model.TelemetrySample>,
        sessionStart: Instant,
        sessionEnd: Instant,
        zoneOffset: ZoneOffset,
        rideId: String
    ): List<SpeedRecord> {
        return samples.chunked(SERIES_CHUNK_SIZE).mapIndexedNotNull { idx, chunk ->
            val speedSamples = chunk.map { s ->
                SpeedRecord.Sample(
                    time = Instant.ofEpochMilli(s.timestampEpochMillis).coerceIn(sessionStart, sessionEnd),
                    speed = Velocity.metersPerSecond(max(0.0, s.speedMetersPerSecond))
                )
            }
            if (speedSamples.isEmpty()) return@mapIndexedNotNull null
            val first = speedSamples.first().time
            val last = speedSamples.last().time.let { if (it.isAfter(first)) it else first.plusMillis(1) }
            SpeedRecord(
                startTime = first,
                startZoneOffset = zoneOffset,
                endTime = last,
                endZoneOffset = zoneOffset,
                samples = speedSamples,
                metadata = Metadata.manualEntry(clientRecordId = "bayride-$rideId-spd-$idx")
            )
        }
    }

    private fun buildHeartRateRecords(
        samples: List<com.bayride.app.model.TelemetrySample>,
        sessionStart: Instant,
        sessionEnd: Instant,
        zoneOffset: ZoneOffset,
        rideId: String
    ): List<HeartRateRecord> {
        val withHr = samples.filter { (it.heartRateBPM ?: 0) > 0 }
        if (withHr.isEmpty()) return emptyList()
        return withHr.chunked(SERIES_CHUNK_SIZE).mapIndexedNotNull { idx, chunk ->
            val hrSamples = chunk.map { s ->
                HeartRateRecord.Sample(
                    time = Instant.ofEpochMilli(s.timestampEpochMillis).coerceIn(sessionStart, sessionEnd),
                    beatsPerMinute = (s.heartRateBPM ?: 1).coerceIn(1, 300).toLong()
                )
            }
            if (hrSamples.isEmpty()) return@mapIndexedNotNull null
            val first = hrSamples.first().time
            val last = hrSamples.last().time.let { if (it.isAfter(first)) it else first.plusMillis(1) }
            HeartRateRecord(
                startTime = first,
                startZoneOffset = zoneOffset,
                endTime = last,
                endZoneOffset = zoneOffset,
                samples = hrSamples,
                metadata = Metadata.manualEntry(clientRecordId = "bayride-$rideId-hr-$idx")
            )
        }
    }

    private fun ensureClient(): HealthConnectClient? {
        if (client == null) refreshStatus()
        return client
    }

    companion object {
        private const val TAG = "HealthConnectService"
        private const val BATCH_SIZE = 500
        private const val SERIES_CHUNK_SIZE = 500
    }
}
