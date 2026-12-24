package com.bayride.app

import com.bayride.app.integrations.StravaSegmentCache
import com.bayride.app.integrations.StravaService
import com.bayride.app.integrations.StravaTokenStorage
import com.bayride.app.model.StravaDetailedSegment
import com.bayride.app.model.StravaException
import com.bayride.app.model.StravaSegmentEffortsResult
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StravaSegmentsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class InMemoryTokenStorage : StravaTokenStorage {
        private val map = mutableMapOf<String, String>()
        override fun get(key: String): String? = map[key]
        override fun set(key: String, value: String) { map[key] = value }
        override fun delete(key: String) { map.remove(key) }
    }

    private fun connectedStorage(
        grantedScope: String = StravaService.REQUIRED_SCOPE,
        isSubscriber: Boolean? = null
    ): InMemoryTokenStorage = InMemoryTokenStorage().apply {
        set("strava.clientId", "12345")
        set("strava.clientSecret", "secret")
        set("strava.accessToken", "test-access-token")
        set("strava.refreshToken", "test-refresh-token")
        set("strava.expiresAt", ((System.currentTimeMillis() / 1000.0) + 3600.0).toString())
        set("strava.grantedScope", grantedScope)
        if (isSubscriber != null) {
            set("strava.athleteId", "42")
            set("strava.isSubscriber", isSubscriber.toString())
        }
    }

    private fun mockClient(handler: (String, String) -> Pair<Int, String>): OkHttpClient {
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val (code, body) = handler(req.method, req.url.toString())
            val mediaType = if (body.trimStart().startsWith("<")) {
                "application/gpx+xml".toMediaType()
            } else {
                "application/json".toMediaType()
            }
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "ERR")
                .body(body.toResponseBody(mediaType))
                .build()
        }
        return OkHttpClient.Builder().addInterceptor(interceptor).build()
    }

    @Test
    fun oauthAuthorizationUrlIncludesExpandedScopeAndDetectsLegacyScopeUpgrade() {
        val legacyStorage = connectedStorage(grantedScope = "read,activity:write")
        val cache = StravaSegmentCache(tempFolder.newFolder("cache_scope"))
        val service = StravaService(storage = legacyStorage, segmentCache = cache, httpClient = mockClient { _, _ -> 200 to "{}" })

        assertTrue(service.state.value.needsScopeUpgrade)
        val authUrl = service.buildAuthorizationUrl().getOrThrow()
        assertTrue(authUrl.contains("read%2Cread_all%2Cprofile%3Aread_all%2Cactivity%3Aread_all%2Cactivity%3Awrite"))

        val upgradeUrl = service.buildScopeUpgradeAuthorizationUrl().getOrThrow()
        assertTrue(upgradeUrl.contains("approval_prompt=force"))

        val modernService = StravaService(
            storage = connectedStorage(grantedScope = StravaService.REQUIRED_SCOPE),
            segmentCache = StravaSegmentCache(tempFolder.newFolder("cache_scope_modern")),
            httpClient = mockClient { _, _ -> 200 to "{}" }
        )
        assertFalse(modernService.state.value.needsScopeUpgrade)
    }

    @Test
    fun segmentCacheEnforcesSevenDayTtlAndDisconnectWipesAll() {
        var now = 1_700_000_000_000L
        val cacheDir = tempFolder.newFolder("cache_ttl")
        val cache = StravaSegmentCache(cacheDir = cacheDir, clockMillis = { now })

        val detail = StravaDetailedSegment(id = 8109834L, name = "Old La Honda", distance = 5200.0, averageGrade = 7.7)
        cache.put("segment:detail:8109834", detail, StravaDetailedSegment.serializer())
        assertEquals(1, cache.entryCount)
        assertNotNull(cache.get("segment:detail:8109834", StravaDetailedSegment.serializer()))

        // Advance 6 days -> still valid
        now += 6L * 24L * 60L * 60L * 1000L
        assertNotNull(cache.get("segment:detail:8109834", StravaDetailedSegment.serializer()))

        // Advance past 7 days -> expired and evicted
        now += 2L * 24L * 60L * 60L * 1000L
        assertNull(cache.get("segment:detail:8109834", StravaDetailedSegment.serializer()))
        assertEquals(0, cache.entryCount)

        // Disconnect must wipe cache
        cache.put("segment:detail:8109834", detail, StravaDetailedSegment.serializer())
        assertEquals(1, cache.entryCount)
        val service = StravaService(
            storage = connectedStorage(),
            segmentCache = cache,
            httpClient = mockClient { _, _ -> 200 to "{}" }
        )
        service.disconnect()
        assertEquals(0, cache.entryCount)
        assertEquals(0, service.state.value.cachedEntryCount)
        assertFalse(service.state.value.isConnected)
    }

    @Test
    fun fetchSegmentDetailDecodesXomsAthleteStatsAndLocalLegendAndCaches() = runBlocking {
        var networkCalls = 0
        val service = StravaService(
            storage = connectedStorage(),
            segmentCache = StravaSegmentCache(tempFolder.newFolder("cache_detail")),
            httpClient = mockClient { _, url ->
                assertFalse("Forbidden endpoint called: $url", url.contains("/segments/explore"))
                assertFalse("Forbidden endpoint called: $url", url.contains("/leaderboard"))
                assertFalse("Forbidden endpoint called: $url", url.contains("/clubs"))
                networkCalls++
                200 to """
                    {
                      "id": 8109834,
                      "name": "Old La Honda (Bridge to Mailboxes)",
                      "distance": 5200.0,
                      "average_grade": 7.7,
                      "climb_category": 3,
                      "starred": true,
                      "xoms": { "kom": "14:45", "qom": "17:20", "overall": "14:45" },
                      "athlete_segment_stats": { "pr_elapsed_time": 1180, "pr_date": "2026-05-01", "effort_count": 14 },
                      "local_legend": { "athlete_id": 99, "title": "Jane Doe", "effort_count": "22" }
                    }
                """.trimIndent()
            }
        )

        val first = service.fetchSegmentDetail(8109834L).getOrThrow()
        assertEquals(1, networkCalls)
        assertEquals("14:45", first.xoms?.kom)
        assertEquals(1180, first.athleteSegmentStats?.prElapsedTime)
        assertEquals("Jane Doe", first.localLegend?.title)

        val second = service.fetchSegmentDetail(8109834L).getOrThrow()
        assertEquals(1, networkCalls) // Served from 7-day cache
        assertEquals(first.name, second.name)
    }

    @Test
    fun fetchSegmentEffortsHandles402And403AsSubscriptionRequired() = runBlocking {
        val service402 = StravaService(
            storage = connectedStorage(),
            segmentCache = StravaSegmentCache(tempFolder.newFolder("cache_402")),
            httpClient = mockClient { _, _ -> 402 to """{"message":"Subscription required"}""" }
        )
        val res402 = service402.fetchSegmentEfforts(8109834L).getOrThrow()
        assertTrue(res402 is StravaSegmentEffortsResult.SubscriptionRequired)

        val service403 = StravaService(
            storage = connectedStorage(),
            segmentCache = StravaSegmentCache(tempFolder.newFolder("cache_403")),
            httpClient = mockClient { _, _ -> 403 to """{"message":"Forbidden"}""" }
        )
        val res403 = service403.fetchSegmentEfforts(8109834L).getOrThrow()
        assertTrue(res403 is StravaSegmentEffortsResult.SubscriptionRequired)

        val effortStream402 = service402.fetchEffortStreams(
            effortId = 100L,
            segmentId = 8109834L,
            segmentName = "Old La Honda"
        )
        assertTrue(effortStream402.isFailure)
        assertTrue(effortStream402.exceptionOrNull() is StravaException.SubscriptionRequired)
    }

    @Test
    fun importStravaRouteParsesGpxAndAttachesMatchedSegments() = runBlocking {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk><name>OLH Loop</name><trkseg>
                <trkpt lat="37.3800" lon="-122.2600"><ele>100</ele></trkpt>
                <trkpt lat="37.3820" lon="-122.2600"><ele>118</ele></trkpt>
                <trkpt lat="37.3840" lon="-122.2600"><ele>136</ele></trkpt>
                <trkpt lat="37.3860" lon="-122.2600"><ele>154</ele></trkpt>
                <trkpt lat="37.3880" lon="-122.2600"><ele>172</ele></trkpt>
                <trkpt lat="37.3900" lon="-122.2600"><ele>190</ele></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()
        val routeJson = """
            {
              "id": 777,
              "name": "OLH Loop",
              "distance": 1112.0,
              "elevation_gain": 90.0,
              "segments": [
                {
                  "id": 888,
                  "name": "Mid Climb",
                  "distance": 667.0,
                  "average_grade": 8.0,
                  "climb_category": 2,
                  "start_latlng": [37.3820, -122.2600],
                  "end_latlng": [37.3880, -122.2600],
                  "starred": false
                }
              ]
            }
        """.trimIndent()

        val service = StravaService(
            storage = connectedStorage(),
            segmentCache = StravaSegmentCache(tempFolder.newFolder("cache_route")),
            httpClient = mockClient { _, url ->
                when {
                    url.endsWith("/routes/777") -> 200 to routeJson
                    url.endsWith("/routes/777/export_gpx") -> 200 to gpx
                    else -> 404 to "{}"
                }
            }
        )

        val imported = service.importStravaRoute(777L).getOrThrow()
        assertEquals("strava_route_777", imported.route.id)
        assertEquals("OLH Loop", imported.route.name)
        assertEquals(1, imported.matchedSegments.size)
        assertEquals(888L, imported.matchedSegments[0].stravaSegmentId)
    }

    @Test
    fun fetchAthleteProfileUpdatesSubscriberFlag() = runBlocking {
        val service = StravaService(
            storage = connectedStorage(),
            segmentCache = StravaSegmentCache(tempFolder.newFolder("cache_athlete")),
            httpClient = mockClient { _, url ->
                if (url.endsWith("/athlete")) {
                    200 to """{"id":101,"firstname":"Alex","lastname":"Rider","summit":true}"""
                } else {
                    404 to "{}"
                }
            }
        )

        val profile = service.fetchAthleteProfile().getOrThrow()
        assertEquals(101L, profile.id)
        assertTrue(profile.summit)
        assertTrue(service.state.value.isSubscriber)
        assertEquals(101L, service.state.value.athleteId)
        assertEquals("Alex Rider", service.state.value.athleteName)
    }
}
