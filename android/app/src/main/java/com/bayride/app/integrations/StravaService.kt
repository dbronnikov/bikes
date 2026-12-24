package com.bayride.app.integrations

import android.content.Context
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.bayride.app.contracts.StravaClientService
import com.bayride.app.contracts.StravaUiState
import com.bayride.app.engine.GhostEngine
import com.bayride.app.engine.GpxParser
import com.bayride.app.engine.SegmentEngine
import com.bayride.app.model.GhostTrack
import com.bayride.app.model.ImportedStravaRoute
import com.bayride.app.model.LatLon
import com.bayride.app.model.RideRecord
import com.bayride.app.model.SegmentSource
import com.bayride.app.model.StravaAthleteProfile
import com.bayride.app.model.StravaDetailedSegment
import com.bayride.app.model.StravaException
import com.bayride.app.model.StravaRouteSummary
import com.bayride.app.model.StravaSegmentEffort
import com.bayride.app.model.StravaSegmentEffortsResult
import com.bayride.app.model.StravaStreamSet
import com.bayride.app.model.StravaSummarySegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Simple key-value storage abstraction so [StravaService] is unit-testable on the JVM without Keystore.
 */
interface StravaTokenStorage {
    fun get(key: String): String?
    fun set(key: String, value: String)
    fun delete(key: String)
}

class SecureStorageTokenAdapter(private val secureStorage: SecureStorage) : StravaTokenStorage {
    override fun get(key: String): String? = secureStorage.get(key)
    override fun set(key: String, value: String) = secureStorage.set(key, value)
    override fun delete(key: String) = secureStorage.delete(key)
}

/**
 * Strava OAuth 2.0 + multipart .FIT upload + API v3 Segments & Routes service implementing [StravaClientService].
 *
 * Compliance guarantees:
 * - Never calls `/segments/explore`, `/segments/{id}/leaderboard`, `/clubs/`, or followers endpoints.
 * - Enforces a strict 7-day TTL in [StravaSegmentCache] and wipes the cache on [disconnect].
 * - Maps HTTP 402 / 403 on `/segment_efforts` (and non-`summit` athletes) to [StravaSegmentEffortsResult.SubscriptionRequired].
 */
class StravaService(
    private val storage: StravaTokenStorage,
    val segmentCache: StravaSegmentCache,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val tokenUrl: String = DEFAULT_TOKEN_URL
) : StravaClientService {

    constructor(
        context: Context,
        secureStorage: SecureStorage = SecureStorage(context),
        httpClient: OkHttpClient = defaultHttpClient(),
        segmentCache: StravaSegmentCache = StravaSegmentCache(context)
    ) : this(
        storage = SecureStorageTokenAdapter(secureStorage),
        segmentCache = segmentCache,
        httpClient = httpClient
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(StravaUiState())
    override val state: StateFlow<StravaUiState> = _state.asStateFlow()

    init {
        val cid = storage.get(Keys.CLIENT_ID).orEmpty()
        val secret = storage.get(Keys.CLIENT_SECRET).orEmpty()
        val athlete = storage.get(Keys.ATHLETE_NAME)
        val athleteId = storage.get(Keys.ATHLETE_ID)?.toLongOrNull()
        val isSubscriber = storage.get(Keys.IS_SUBSCRIBER)?.toBooleanStrictOrNull() ?: false
        val grantedScope = storage.get(Keys.GRANTED_SCOPE)
        val hasToken = !storage.get(Keys.REFRESH_TOKEN).isNullOrEmpty()
        val needsUpgrade = computeNeedsScopeUpgrade(hasToken, grantedScope)

        val cachedStarred = segmentCache.get(
            CacheKeys.STARRED_SEGMENTS,
            ListSerializer(StravaSummarySegment.serializer())
        ).orEmpty()
        val cachedRoutes = if (athleteId != null) {
            segmentCache.get(
                CacheKeys.athleteRoutes(athleteId),
                ListSerializer(StravaRouteSummary.serializer())
            ).orEmpty()
        } else {
            emptyList()
        }

        _state.value = StravaUiState(
            clientId = cid,
            clientSecret = secret,
            isConnected = hasToken,
            athleteName = athlete,
            statusMessage = when {
                hasToken && !athlete.isNullOrBlank() -> "Connected as $athlete"
                hasToken -> "Connected"
                else -> "Not connected"
            },
            grantedScope = grantedScope,
            needsScopeUpgrade = needsUpgrade,
            athleteId = athleteId,
            isSubscriber = isSubscriber,
            starredSegments = cachedStarred,
            stravaRoutes = cachedRoutes,
            cachedEntryCount = segmentCache.entryCount
        )
    }

    override fun updateCredentials(clientId: String, clientSecret: String) {
        val trimmedId = clientId.trim()
        val trimmedSecret = clientSecret.trim()
        storage.set(Keys.CLIENT_ID, trimmedId)
        storage.set(Keys.CLIENT_SECRET, trimmedSecret)
        _state.value = _state.value.copy(
            clientId = trimmedId,
            clientSecret = trimmedSecret
        )
    }

    override fun buildAuthorizationUrl(): Result<String> {
        val cid = _state.value.clientId.trim()
        val secret = _state.value.clientSecret.trim()
        if (cid.isEmpty() || secret.isEmpty()) {
            return Result.failure(
                IllegalStateException("Enter your Strava API Client ID and Client Secret in Settings first.")
            )
        }
        val query = listOf(
            "client_id" to cid,
            "redirect_uri" to REDIRECT_URI,
            "response_type" to "code",
            "approval_prompt" to "auto",
            "scope" to REQUIRED_SCOPE
        ).joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return Result.success("https://www.strava.com/oauth/mobile/authorize?$query")
    }

    override fun buildScopeUpgradeAuthorizationUrl(): Result<String> {
        val cid = _state.value.clientId.trim()
        val secret = _state.value.clientSecret.trim()
        if (cid.isEmpty() || secret.isEmpty()) {
            return Result.failure(
                IllegalStateException("Enter your Strava API Client ID and Client Secret in Settings first.")
            )
        }
        val query = listOf(
            "client_id" to cid,
            "redirect_uri" to REDIRECT_URI,
            "response_type" to "code",
            "approval_prompt" to "force",
            "scope" to REQUIRED_SCOPE
        ).joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return Result.success("https://www.strava.com/oauth/mobile/authorize?$query")
    }

    fun launchOAuth(activityContext: Context, forceReauthorize: Boolean = false): Result<Unit> {
        val urlResult = if (forceReauthorize) buildScopeUpgradeAuthorizationUrl() else buildAuthorizationUrl()
        return urlResult.mapCatching { url ->
            val intent = CustomTabsIntent.Builder().build()
            intent.launchUrl(activityContext, Uri.parse(url))
        }
    }

    suspend fun handleOAuthCallback(uri: Uri): Result<Unit> =
        handleOAuthRedirect(uri.toString())

    override suspend fun handleOAuthRedirect(callbackUri: String): Result<Unit> {
        val params = parseQueryParams(callbackUri)
        val err = params["error"]
        if (!err.isNullOrEmpty()) {
            val msg = "Strava authorization failed: $err"
            _state.value = _state.value.copy(statusMessage = msg)
            return Result.failure(IllegalStateException(msg))
        }
        val code = params["code"]
        if (code.isNullOrEmpty()) {
            val msg = "Strava authorization failed: Authorization code missing from redirect."
            _state.value = _state.value.copy(statusMessage = msg)
            return Result.failure(IllegalStateException(msg))
        }
        val redirectScope = params["scope"]?.takeIf { it.isNotBlank() }

        val cid = _state.value.clientId.trim()
        val secret = _state.value.clientSecret.trim()
        if (cid.isEmpty() || secret.isEmpty()) {
            return Result.failure(
                IllegalStateException("Enter your Strava API Client ID and Client Secret in Settings first.")
            )
        }

        return try {
            val tokenResp = exchangeCodeForToken(code = code, clientId = cid, clientSecret = secret)
            persistTokens(tokenResp, grantedScope = redirectScope)
            runCatching { fetchAthleteProfile() }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val msg = "Strava authorization failed: ${t.message ?: "Unknown error"}"
            _state.value = _state.value.copy(statusMessage = msg)
            Result.failure(t)
        }
    }

    override fun disconnect() {
        storage.delete(Keys.ACCESS_TOKEN)
        storage.delete(Keys.REFRESH_TOKEN)
        storage.delete(Keys.EXPIRES_AT)
        storage.delete(Keys.ATHLETE_NAME)
        storage.delete(Keys.ATHLETE_ID)
        storage.delete(Keys.IS_SUBSCRIBER)
        storage.delete(Keys.GRANTED_SCOPE)
        segmentCache.clearAll()
        _state.value = _state.value.copy(
            isConnected = false,
            athleteName = null,
            statusMessage = "Not connected",
            grantedScope = null,
            needsScopeUpgrade = false,
            athleteId = null,
            isSubscriber = false,
            starredSegments = emptyList(),
            stravaRoutes = emptyList(),
            cachedEntryCount = segmentCache.entryCount
        )
    }

    fun clearCache() = clearSegmentCache()

    override fun clearSegmentCache() {
        segmentCache.clearAll()
        _state.value = _state.value.copy(
            starredSegments = emptyList(),
            stravaRoutes = emptyList(),
            cachedEntryCount = segmentCache.entryCount
        )
    }

    suspend fun validAccessToken(): String {
        val refreshToken = storage.get(Keys.REFRESH_TOKEN)
        if (refreshToken.isNullOrEmpty()) {
            throw IllegalStateException("Connect your Strava account in Settings first.")
        }

        val expiresAt = storage.get(Keys.EXPIRES_AT)?.toDoubleOrNull() ?: 0.0
        val cachedAccess = storage.get(Keys.ACCESS_TOKEN)
        val nowSeconds = System.currentTimeMillis() / 1000.0
        if (!cachedAccess.isNullOrEmpty() && nowSeconds < expiresAt - TOKEN_REFRESH_BUFFER_SECONDS) {
            return cachedAccess
        }

        val cid = _state.value.clientId.trim()
        val secret = _state.value.clientSecret.trim()
        if (cid.isEmpty() || secret.isEmpty()) {
            throw IllegalStateException("Enter your Strava API Client ID and Client Secret in Settings first.")
        }

        val refreshed = refreshAccessToken(
            refreshToken = refreshToken,
            clientId = cid,
            clientSecret = secret
        )
        persistTokens(refreshed, grantedScope = storage.get(Keys.GRANTED_SCOPE))
        return refreshed.accessToken
    }

    override suspend fun uploadRide(
        ride: RideRecord,
        fitData: ByteArray,
        sportType: String
    ): Result<Long> {
        return try {
            val token = validAccessToken()
            val rideTitle = if (!ride.workoutName.isNullOrBlank()) {
                "BayRide: ${ride.routeName} • ${ride.workoutName}"
            } else {
                "BayRide: ${ride.routeName}"
            }
            val deviceDesc = if (ride.usedSimulator) "BayRide Virtual Simulator" else "Smart Bike / Trainer"
            val desc = "Ridden on $deviceDesc via BayRide. NP ${ride.normalizedPowerWatts}W • TSS ${ride.tss.roundToInt()}"
            val fileName = "bayride-${ride.id}.fit"

            val initial = postUpload(
                token = token,
                rideTitle = rideTitle,
                description = desc,
                sportType = sportType,
                fileName = fileName,
                fitData = fitData
            )
            if (!initial.error.isNullOrEmpty()) {
                return Result.failure(IllegalStateException("Strava upload failed: ${initial.error}"))
            }
            initial.activityId?.let { return Result.success(it) }

            val uploadId = initial.id
            repeat(MAX_POLL_ATTEMPTS) {
                delay(POLL_INTERVAL_MS)
                val poll = pollUpload(token = token, uploadId = uploadId) ?: return@repeat
                if (!poll.error.isNullOrEmpty()) {
                    return Result.failure(IllegalStateException("Strava upload failed: ${poll.error}"))
                }
                poll.activityId?.let { return Result.success(it) }
            }

            Result.failure(
                IllegalStateException("Strava is still processing this ride. Check your Strava feed in a moment.")
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    // MARK: - Strava API v3 Athlete, Segments & Routes

    override suspend fun fetchAthleteProfile(): Result<StravaAthleteProfile> = runCatchingSuspend {
        val token = validAccessToken()
        val body = authorizedGet("$apiBaseUrl/athlete", token)
        val profile = json.decodeFromString<StravaAthleteProfile>(body)
        storage.set(Keys.ATHLETE_ID, profile.id.toString())
        storage.set(Keys.IS_SUBSCRIBER, profile.summit.toString())
        profile.fullName?.let { storage.set(Keys.ATHLETE_NAME, it) }
        _state.value = _state.value.copy(
            athleteId = profile.id,
            athleteName = profile.fullName ?: _state.value.athleteName,
            isSubscriber = profile.summit,
            statusMessage = profile.fullName?.let { "Connected as $it" } ?: _state.value.statusMessage
        )
        profile
    }

    override suspend fun fetchSegmentDetail(id: Long, forceRefresh: Boolean): Result<StravaDetailedSegment> =
        runCatchingSuspend {
            val cacheKey = CacheKeys.segmentDetail(id)
            if (!forceRefresh) {
                segmentCache.get(cacheKey, StravaDetailedSegment.serializer())?.let { return@runCatchingSuspend it }
            }
            val token = validAccessToken()
            val body = authorizedGet("$apiBaseUrl/segments/$id", token)
            val detail = json.decodeFromString<StravaDetailedSegment>(body)
            segmentCache.put(cacheKey, detail, StravaDetailedSegment.serializer())
            refreshCacheCount()
            detail
        }

    override suspend fun fetchStarredSegments(forceRefresh: Boolean): Result<List<StravaSummarySegment>> =
        runCatchingSuspend {
            if (!forceRefresh) {
                segmentCache.get(
                    CacheKeys.STARRED_SEGMENTS,
                    ListSerializer(StravaSummarySegment.serializer())
                )?.let { cached ->
                    _state.value = _state.value.copy(starredSegments = cached, cachedEntryCount = segmentCache.entryCount)
                    return@runCatchingSuspend cached
                }
            }
            val token = validAccessToken()
            val body = authorizedGet("$apiBaseUrl/segments/starred?per_page=100", token)
            val list = json.decodeFromString(ListSerializer(StravaSummarySegment.serializer()), body)
            segmentCache.put(CacheKeys.STARRED_SEGMENTS, list, ListSerializer(StravaSummarySegment.serializer()))
            _state.value = _state.value.copy(
                starredSegments = list,
                cachedEntryCount = segmentCache.entryCount
            )
            list
        }

    override suspend fun setSegmentStarred(id: Long, starred: Boolean): Result<StravaDetailedSegment> =
        runCatchingSuspend {
            val token = validAccessToken()
            val body = authorizedPutForm(
                url = "$apiBaseUrl/segments/$id/starred",
                token = token,
                form = FormBody.Builder().add("starred", starred.toString()).build()
            )
            val detail = json.decodeFromString<StravaDetailedSegment>(body)
            segmentCache.put(CacheKeys.segmentDetail(id), detail, StravaDetailedSegment.serializer())
            segmentCache.remove(CacheKeys.STARRED_SEGMENTS)
            val updatedStarred = _state.value.starredSegments.toMutableList()
            val existingIdx = updatedStarred.indexOfFirst { it.id == id }
            if (starred && existingIdx < 0) {
                updatedStarred.add(
                    StravaSummarySegment(
                        id = detail.id,
                        name = detail.name,
                        activityType = detail.activityType,
                        distance = detail.distance,
                        averageGrade = detail.averageGrade,
                        maximumGrade = detail.maximumGrade,
                        elevationHigh = detail.elevationHigh,
                        elevationLow = detail.elevationLow,
                        totalElevationGain = detail.totalElevationGain,
                        climbCategory = detail.climbCategory,
                        startLatLng = detail.startLatLng,
                        endLatLng = detail.endLatLng,
                        starred = true,
                        map = detail.map
                    )
                )
            } else if (!starred && existingIdx >= 0) {
                updatedStarred.removeAt(existingIdx)
            }
            _state.value = _state.value.copy(
                starredSegments = updatedStarred,
                cachedEntryCount = segmentCache.entryCount
            )
            detail
        }

    override suspend fun fetchSegmentStreams(id: Long, forceRefresh: Boolean): Result<StravaStreamSet> =
        runCatchingSuspend {
            val cacheKey = CacheKeys.segmentStreams(id)
            if (!forceRefresh) {
                segmentCache.get(cacheKey, StravaStreamSet.serializer())?.let { return@runCatchingSuspend it }
            }
            val token = validAccessToken()
            val body = authorizedGet(
                "$apiBaseUrl/segments/$id/streams?keys=latlng,distance,altitude&key_by_type=true",
                token
            )
            val parsed = parseKeyedStreams(body)
            segmentCache.put(cacheKey, parsed, StravaStreamSet.serializer())
            refreshCacheCount()
            parsed
        }

    override suspend fun fetchSegmentEfforts(segmentId: Long): Result<StravaSegmentEffortsResult> =
        runCatchingSuspend {
            if (_state.value.athleteId != null && !_state.value.isSubscriber) {
                return@runCatchingSuspend StravaSegmentEffortsResult.SubscriptionRequired(
                    "Strava subscription required to load segment effort history."
                )
            }
            val token = validAccessToken()
            val request = Request.Builder()
                .url("$apiBaseUrl/segment_efforts?segment_id=$segmentId")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            withContext(Dispatchers.IO) {
                httpClient.newCall(request).execute().use { response ->
                    val responseBody = response.body?.string().orEmpty()
                    if (response.code == 402 || response.code == 403) {
                        return@use StravaSegmentEffortsResult.SubscriptionRequired(
                            "Strava subscription required to access segment efforts (HTTP ${response.code})."
                        )
                    }
                    if (!response.isSuccessful) {
                        throw IllegalStateException(
                            "Failed to load segment efforts (${response.code}): ${responseBody.take(200)}"
                        )
                    }
                    val efforts = json.decodeFromString(
                        ListSerializer(StravaSegmentEffort.serializer()),
                        responseBody
                    )
                    StravaSegmentEffortsResult.Success(efforts)
                }
            }
        }

    override suspend fun fetchEffortStreams(
        effortId: Long,
        segmentId: Long,
        segmentName: String,
        routeId: String?,
        routeStartOffsetMeters: Double,
        label: String
    ): Result<GhostTrack> = runCatchingSuspend {
        val cacheKey = CacheKeys.effortStreams(effortId)
        val streamSet = segmentCache.get(cacheKey, StravaStreamSet.serializer()) ?: run {
            val token = validAccessToken()
            val request = Request.Builder()
                .url(
                    "$apiBaseUrl/segment_efforts/$effortId/streams" +
                        "?keys=time,distance,altitude,watts,heartrate,cadence,velocity_smooth&key_by_type=true"
                )
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val body = withContext(Dispatchers.IO) {
                httpClient.newCall(request).execute().use { response ->
                    val responseBody = response.body?.string().orEmpty()
                    if (response.code == 402 || response.code == 403) {
                        throw StravaException.SubscriptionRequired(
                            "Strava subscription required to access effort streams (HTTP ${response.code})."
                        )
                    }
                    if (!response.isSuccessful) {
                        throw IllegalStateException(
                            "Failed to load effort streams (${response.code}): ${responseBody.take(200)}"
                        )
                    }
                    responseBody
                }
            }
            val parsed = parseKeyedStreams(body)
            segmentCache.put(cacheKey, parsed, StravaStreamSet.serializer())
            refreshCacheCount()
            parsed
        }
        GhostEngine.fromStravaEffortStreams(
            effortId = effortId,
            segmentId = segmentId,
            segmentName = segmentName,
            routeId = routeId,
            routeStartOffsetMeters = routeStartOffsetMeters,
            streams = streamSet,
            label = label
        ) ?: throw IllegalStateException("Effort stream did not contain distance/time samples.")
    }

    override suspend fun fetchActivitySegmentEfforts(activityId: Long): Result<List<StravaSegmentEffort>> =
        runCatchingSuspend {
            val token = validAccessToken()
            val body = authorizedGet("$apiBaseUrl/activities/$activityId?include_all_efforts=true", token)
            val detailed = json.decodeFromString<StravaActivityEffortsWrapper>(body)
            detailed.segmentEfforts
        }

    override suspend fun fetchAthleteRoutes(forceRefresh: Boolean): Result<List<StravaRouteSummary>> =
        runCatchingSuspend {
            val athleteId = _state.value.athleteId ?: fetchAthleteProfile().getOrThrow().id
            val cacheKey = CacheKeys.athleteRoutes(athleteId)
            if (!forceRefresh) {
                segmentCache.get(cacheKey, ListSerializer(StravaRouteSummary.serializer()))?.let { cached ->
                    _state.value = _state.value.copy(stravaRoutes = cached, cachedEntryCount = segmentCache.entryCount)
                    return@runCatchingSuspend cached
                }
            }
            val token = validAccessToken()
            val body = authorizedGet("$apiBaseUrl/athletes/$athleteId/routes?per_page=50", token)
            val routes = json.decodeFromString(ListSerializer(StravaRouteSummary.serializer()), body)
            segmentCache.put(cacheKey, routes, ListSerializer(StravaRouteSummary.serializer()))
            _state.value = _state.value.copy(
                stravaRoutes = routes,
                cachedEntryCount = segmentCache.entryCount
            )
            routes
        }

    override suspend fun fetchRouteDetail(id: Long, forceRefresh: Boolean): Result<StravaRouteSummary> =
        runCatchingSuspend {
            val cacheKey = CacheKeys.routeDetail(id)
            if (!forceRefresh) {
                segmentCache.get(cacheKey, StravaRouteSummary.serializer())?.let { return@runCatchingSuspend it }
            }
            val token = validAccessToken()
            val body = authorizedGet("$apiBaseUrl/routes/$id", token)
            val route = json.decodeFromString<StravaRouteSummary>(body)
            segmentCache.put(cacheKey, route, StravaRouteSummary.serializer())
            refreshCacheCount()
            route
        }

    override suspend fun importStravaRoute(id: Long): Result<ImportedStravaRoute> = runCatchingSuspend {
        val token = validAccessToken()
        val detail = fetchRouteDetail(id).getOrNull()
        val gpxBytes = authorizedGetBytes("$apiBaseUrl/routes/$id/export_gpx", token)
        val parsedRoute = GpxParser.parse(
            bytes = gpxBytes,
            fallbackName = detail?.name ?: "Strava Route $id"
        ).getOrThrow().copy(
            id = "strava_route_$id",
            region = "Strava Route",
            isCustom = true
        )
        val matched = if (detail != null && detail.segments.isNotEmpty()) {
            SegmentEngine.matchStravaSegments(
                stravaSegments = detail.segments,
                route = parsedRoute,
                source = SegmentSource.StravaRoute
            )
        } else {
            emptyList()
        }
        ImportedStravaRoute(route = parsedRoute, matchedSegments = matched)
    }

    // MARK: - Helpers

    private suspend fun <T> runCatchingSuspend(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private fun refreshCacheCount() {
        _state.value = _state.value.copy(cachedEntryCount = segmentCache.entryCount)
    }

    private suspend fun authorizedGet(url: String, token: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Strava API error (${response.code}): ${responseBody.take(200)}")
            }
            responseBody
        }
    }

    private suspend fun authorizedGetBytes(url: String, token: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            val bytes = response.body?.bytes() ?: ByteArray(0)
            if (!response.isSuccessful) {
                throw IllegalStateException("Strava API error (${response.code})")
            }
            bytes
        }
    }

    private suspend fun authorizedPutForm(url: String, token: String, form: FormBody): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .put(form)
                .build()
            httpClient.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("Strava API error (${response.code}): ${responseBody.take(200)}")
                }
                responseBody
            }
        }

    internal fun parseKeyedStreams(rawJson: String): StravaStreamSet {
        val root = json.parseToJsonElement(rawJson).jsonObject
        fun doubleList(key: String): List<Double> {
            val arr = (root[key] as? JsonObject)?.get("data") as? JsonArray ?: return emptyList()
            return arr.mapNotNull { it.jsonPrimitive.doubleOrNull }
        }
        val latlng = ((root["latlng"] as? JsonObject)?.get("data") as? JsonArray)
            ?.mapNotNull { pair ->
                val items = runCatching { pair.jsonArray }.getOrNull() ?: return@mapNotNull null
                if (items.size < 2) return@mapNotNull null
                val lat = items[0].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
                val lon = items[1].jsonPrimitive.doubleOrNull ?: return@mapNotNull null
                LatLon(lat, lon)
            }
            .orEmpty()

        return StravaStreamSet(
            latlng = latlng,
            distance = doubleList("distance"),
            altitude = doubleList("altitude"),
            time = doubleList("time"),
            watts = doubleList("watts"),
            heartrate = doubleList("heartrate"),
            cadence = doubleList("cadence"),
            velocitySmooth = doubleList("velocity_smooth")
        )
    }

    private suspend fun exchangeCodeForToken(
        code: String,
        clientId: String,
        clientSecret: String
    ): StravaTokenResponse = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("client_secret", clientSecret)
            .add("code", code)
            .add("grant_type", "authorization_code")
            .build()
        val request = Request.Builder()
            .url(tokenUrl)
            .post(body)
            .build()
        httpClient.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException(responseBody.ifBlank { "Token exchange failed (${response.code})" })
            }
            json.decodeFromString<StravaTokenResponse>(responseBody)
        }
    }

    private suspend fun refreshAccessToken(
        refreshToken: String,
        clientId: String,
        clientSecret: String
    ): StravaTokenResponse = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("client_secret", clientSecret)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .build()
        val request = Request.Builder()
            .url(tokenUrl)
            .post(body)
            .build()
        httpClient.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException(responseBody.ifBlank { "Token refresh failed (${response.code})" })
            }
            json.decodeFromString<StravaTokenResponse>(responseBody)
        }
    }

    private suspend fun postUpload(
        token: String,
        rideTitle: String,
        description: String,
        sportType: String,
        fileName: String,
        fitData: ByteArray
    ): StravaUploadResponse = withContext(Dispatchers.IO) {
        val fileBody = fitData.toRequestBody("application/octet-stream".toMediaType())
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("data_type", "fit")
            .addFormDataPart("sport_type", sportType)
            .addFormDataPart("trainer", "0")
            .addFormDataPart("name", rideTitle)
            .addFormDataPart("description", description)
            .addFormDataPart("external_id", fileName)
            .addFormDataPart("file", fileName, fileBody)
            .build()

        val request = Request.Builder()
            .url("$apiBaseUrl/uploads")
            .header("Authorization", "Bearer $token")
            .post(multipart)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Strava upload failed: ${responseBody.ifBlank { "HTTP ${response.code}" }}")
            }
            json.decodeFromString<StravaUploadResponse>(responseBody)
        }
    }

    private suspend fun pollUpload(token: String, uploadId: Long): StravaUploadResponse? =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("$apiBaseUrl/uploads/$uploadId")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val responseBody = response.body?.string().orEmpty()
                if (responseBody.isBlank()) return@use null
                runCatching { json.decodeFromString<StravaUploadResponse>(responseBody) }.getOrNull()
            }
        }

    private fun persistTokens(response: StravaTokenResponse, grantedScope: String?) {
        storage.set(Keys.ACCESS_TOKEN, response.accessToken)
        storage.set(Keys.REFRESH_TOKEN, response.refreshToken)
        storage.set(Keys.EXPIRES_AT, response.expiresAt.toString())
        if (!grantedScope.isNullOrBlank()) {
            storage.set(Keys.GRANTED_SCOPE, grantedScope)
        }

        val athleteFull = response.athlete?.let { a ->
            listOfNotNull(a.firstname, a.lastname)
                .joinToString(" ")
                .trim()
                .takeIf { it.isNotEmpty() }
        }
        val effectiveAthlete = athleteFull ?: _state.value.athleteName
        if (!athleteFull.isNullOrEmpty()) {
            storage.set(Keys.ATHLETE_NAME, athleteFull)
        }
        val athleteId = response.athlete?.id ?: _state.value.athleteId
        if (response.athlete?.id != null) {
            storage.set(Keys.ATHLETE_ID, response.athlete.id.toString())
        }
        val subscriber = response.athlete?.summit ?: _state.value.isSubscriber
        if (response.athlete?.summit != null) {
            storage.set(Keys.IS_SUBSCRIBER, response.athlete.summit.toString())
        }
        val effectiveScope = grantedScope ?: storage.get(Keys.GRANTED_SCOPE)
        _state.value = _state.value.copy(
            isConnected = true,
            athleteName = effectiveAthlete,
            athleteId = athleteId,
            isSubscriber = subscriber,
            grantedScope = effectiveScope,
            needsScopeUpgrade = computeNeedsScopeUpgrade(isConnected = true, grantedScope = effectiveScope),
            statusMessage = if (!effectiveAthlete.isNullOrBlank()) {
                "Connected as $effectiveAthlete"
            } else {
                "Connected"
            }
        )
    }

    private fun computeNeedsScopeUpgrade(isConnected: Boolean, grantedScope: String?): Boolean {
        if (!isConnected) return false
        if (grantedScope.isNullOrBlank()) return true
        val scopes = grantedScope.split(",").map { it.trim().lowercase() }.toSet()
        return !scopes.contains("read_all") ||
            !scopes.contains("profile:read_all") ||
            !scopes.contains("activity:read_all")
    }

    private fun parseQueryParams(rawUri: String): Map<String, String> {
        val query = runCatching { URI(rawUri).rawQuery }.getOrNull() ?: return emptyMap()
        if (query.isBlank()) return emptyMap()
        return query.split("&").mapNotNull { pair ->
            val eq = pair.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val k = URLDecoder.decode(pair.substring(0, eq), "UTF-8")
            val v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
            k to v
        }.toMap()
    }

    @Serializable
    private data class StravaAthlete(
        val id: Long? = null,
        val firstname: String? = null,
        val lastname: String? = null,
        val summit: Boolean? = null
    )

    @Serializable
    private data class StravaTokenResponse(
        @SerialName("access_token") val accessToken: String,
        @SerialName("refresh_token") val refreshToken: String,
        @SerialName("expires_at") val expiresAt: Double,
        val athlete: StravaAthlete? = null
    )

    @Serializable
    private data class StravaUploadResponse(
        val id: Long,
        val error: String? = null,
        val status: String? = null,
        @SerialName("activity_id") val activityId: Long? = null
    )

    @Serializable
    private data class StravaActivityEffortsWrapper(
        @SerialName("segment_efforts") val segmentEfforts: List<StravaSegmentEffort> = emptyList()
    )

    private object Keys {
        const val CLIENT_ID = "strava.clientId"
        const val CLIENT_SECRET = "strava.clientSecret"
        const val ACCESS_TOKEN = "strava.accessToken"
        const val REFRESH_TOKEN = "strava.refreshToken"
        const val EXPIRES_AT = "strava.expiresAt"
        const val ATHLETE_NAME = "strava.athleteName"
        const val ATHLETE_ID = "strava.athleteId"
        const val IS_SUBSCRIBER = "strava.isSubscriber"
        const val GRANTED_SCOPE = "strava.grantedScope"
    }

    internal object CacheKeys {
        const val STARRED_SEGMENTS = "segments:starred"
        fun segmentDetail(id: Long) = "segment:detail:$id"
        fun segmentStreams(id: Long) = "segment:streams:$id"
        fun effortStreams(effortId: Long) = "effort:streams:$effortId"
        fun athleteRoutes(athleteId: Long) = "athlete:routes:$athleteId"
        fun routeDetail(id: Long) = "route:detail:$id"
    }

    companion object {
        const val REDIRECT_URI = "bayride://bayride.app/strava/callback"
        const val CALLBACK_SCHEME = "bayride"
        const val CALLBACK_DOMAIN = "bayride.app"
        const val REQUIRED_SCOPE = "read,read_all,profile:read_all,activity:read_all,activity:write"

        const val DEFAULT_TOKEN_URL = "https://www.strava.com/oauth/token"
        const val DEFAULT_API_BASE_URL = "https://www.strava.com/api/v3"
        private const val TOKEN_REFRESH_BUFFER_SECONDS = 120.0
        private const val MAX_POLL_ATTEMPTS = 15
        private const val POLL_INTERVAL_MS = 2_000L

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
