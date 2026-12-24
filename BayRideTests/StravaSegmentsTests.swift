import XCTest
@testable import BayRide

private final class MockStravaURLProtocol: URLProtocol {
    static var handler: ((URLRequest) throws -> (HTTPURLResponse, Data))?

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let handler = Self.handler else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        do {
            let (resp, data) = try handler(request)
            client?.urlProtocol(self, didReceive: resp, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: data)
            client?.urlProtocolDidFinishLoading(self)
        } catch {
            client?.urlProtocol(self, didFailWithError: error)
        }
    }

    override func stopLoading() {}
}

final class StravaSegmentsTests: XCTestCase {
    private var tempDir: URL!

    override func setUp() {
        super.setUp()
        tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("bayride-strava-tests-\(UUID().uuidString)", isDirectory: true)
        try? FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
    }

    override func tearDown() {
        MockStravaURLProtocol.handler = nil
        if let tempDir {
            try? FileManager.default.removeItem(at: tempDir)
        }
        super.tearDown()
    }

    private func makeMockSession() -> URLSession {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [MockStravaURLProtocol.self]
        return URLSession(configuration: config)
    }

    @MainActor
    func testDetailedSegmentDecodingAndEnrichment() async throws {
        let detailedJSON = """
        {
          "id": 8109834,
          "name": "Old La Honda (Bridge to Mailboxes)",
          "activity_type": "Ride",
          "distance": 5192.4,
          "average_grade": 7.6,
          "climb_category": 3,
          "start_latlng": [37.3845, -122.2591],
          "end_latlng": [37.3674, -122.2886],
          "starred": true,
          "effort_count": 420000,
          "map": {
            "id": "s8109834",
            "polyline": "_p~iF~ps|U_ulLnnqC"
          },
          "xoms": {
            "kom": "13:52",
            "qom": "16:38",
            "overall": "13:52",
            "destination": {
              "href": "strava://segments/8109834/leaderboard",
              "type": "overall",
              "name": "All-Time"
            }
          },
          "athlete_segment_stats": {
            "pr_elapsed_time": 1140,
            "pr_date": "2026-04-12",
            "pr_activity_id": 99887766,
            "effort_count": 7
          },
          "local_legend": {
            "athlete_id": 12345,
            "title": "Jane Doe",
            "effort_count": "24"
          }
        }
        """

        let cache = StravaSegmentCache(directoryURL: tempDir)
        let service = StravaService(
            session: makeMockSession(),
            cache: cache,
            tokenProvider: { "test-token" }
        )

        MockStravaURLProtocol.handler = { req in
            XCTAssertEqual(req.value(forHTTPHeaderField: "Authorization"), "Bearer test-token")
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
            return (resp, Data(detailedJSON.utf8))
        }

        let detail = try await service.fetchSegmentDetail(id: 8109834)
        XCTAssertEqual(detail.id, 8109834)
        XCTAssertEqual(detail.xoms?.kom, "13:52")
        XCTAssertEqual(detail.xoms?.qom, "16:38")
        XCTAssertEqual(detail.athlete_segment_stats?.pr_elapsed_time, 1140)
        XCTAssertEqual(detail.athlete_segment_stats?.effort_count, 7)
        XCTAssertEqual(detail.local_legend?.title, "Jane Doe")
        XCTAssertEqual(detail.starred, true)
        XCTAssertEqual(service.cachedEntryCount, 1)

        // Verify SegmentEngine enrichment
        let base = RouteSegment(
            id: "olh",
            routeId: "old_la_honda",
            stravaSegmentId: 8109834,
            name: "OLH",
            startDistanceMeters: 100,
            endDistanceMeters: 5200,
            distanceMeters: 5100,
            averageGradePercent: 7.5,
            elevationGainMeters: 390,
            climbCategory: 3,
            startLatitude: 37.3845,
            startLongitude: -122.2591,
            endLatitude: 37.3674,
            endLongitude: -122.2886,
            verifiedStravaId: true
        )
        let enriched = SegmentEngine.enrich(base, with: detail)
        XCTAssertEqual(enriched.prElapsedSeconds, 1140)
        XCTAssertEqual(enriched.komElapsedSeconds, 832)
        XCTAssertEqual(enriched.qomElapsedSeconds, 998)
        XCTAssertEqual(enriched.localLegendTitle, "Jane Doe")
        XCTAssertEqual(enriched.effortCount, 7)
        XCTAssertTrue(enriched.isStarred)
    }

    func testCacheEnforcesStrictSevenDayTTL() {
        var now = Date(timeIntervalSince1970: 1_750_000_000)
        let cache = StravaSegmentCache(directoryURL: tempDir, nowProvider: { now })

        cache.set(["hello": "world"], forKey: "k1")
        XCTAssertEqual(cache.cachedEntryCount, 1)
        XCTAssertEqual(cache.get([String: String].self, forKey: "k1")?["hello"], "world")

        // 6 days, 23 hours later -> still valid
        now = now.addingTimeInterval(7 * 24 * 60 * 60 - 3600)
        XCTAssertEqual(cache.cachedEntryCount, 1)
        XCTAssertNotNil(cache.get([String: String].self, forKey: "k1"))

        // Past 7 days -> automatically expired & dropped
        now = now.addingTimeInterval(3601)
        XCTAssertNil(cache.get([String: String].self, forKey: "k1"))
        XCTAssertEqual(cache.cachedEntryCount, 0)

        // Verify disk load also prunes expired entries
        cache.set("keep", forKey: "k2")
        now = now.addingTimeInterval(8 * 24 * 60 * 60)
        let reloaded = StravaSegmentCache(directoryURL: tempDir, nowProvider: { now })
        XCTAssertEqual(reloaded.cachedEntryCount, 0)
        XCTAssertNil(reloaded.get(String.self, forKey: "k2"))
    }

    @MainActor
    func testDisconnectWipesStravaCache() {
        let cache = StravaSegmentCache(directoryURL: tempDir)
        cache.set("cached-segment", forKey: "segment_detail:8109834")
        XCTAssertEqual(cache.cachedEntryCount, 1)

        let service = StravaService(session: makeMockSession(), cache: cache)
        service.disconnect()
        XCTAssertEqual(cache.cachedEntryCount, 0)
        XCTAssertEqual(service.cachedEntryCount, 0)
        XCTAssertFalse(service.isConnected)
        XCTAssertFalse(service.isSubscriber)
    }

    @MainActor
    func testEffortEndpointsMap402And403ToSubscriptionRequired() async {
        let service = StravaService(
            session: makeMockSession(),
            cache: StravaSegmentCache(directoryURL: tempDir),
            tokenProvider: { "test-token" }
        )

        for status in [402, 403] {
            MockStravaURLProtocol.handler = { req in
                let resp = HTTPURLResponse(url: req.url!, statusCode: status, httpVersion: nil, headerFields: nil)!
                return (resp, Data("{\"message\":\"Payment Required\"}".utf8))
            }
            do {
                _ = try await service.fetchSegmentEfforts(segmentId: 8109834)
                XCTFail("Expected StravaError.subscriptionRequired for HTTP \(status)")
            } catch let error as StravaError {
                XCTAssertEqual(error, .subscriptionRequired)
            } catch {
                XCTFail("Unexpected error: \(error)")
            }

            do {
                _ = try await service.fetchEffortStreams(effortId: 999)
                XCTFail("Expected StravaError.subscriptionRequired for HTTP \(status)")
            } catch let error as StravaError {
                XCTAssertEqual(error, .subscriptionRequired)
            } catch {
                XCTFail("Unexpected error: \(error)")
            }
        }
    }

    @MainActor
    func testFetchEffortStreamsConvertsToGhostTrack() async throws {
        let streamJSON = """
        {
          "time": { "data": [0, 30, 60] },
          "distance": { "data": [0, 180, 360] },
          "altitude": { "data": [100, 112, 125] },
          "watts": { "data": [260, 280, 270] },
          "velocity_smooth": { "data": [6.0, 6.0, 6.0] }
        }
        """
        MockStravaURLProtocol.handler = { req in
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
            return (resp, Data(streamJSON.utf8))
        }

        let service = StravaService(
            session: makeMockSession(),
            cache: StravaSegmentCache(directoryURL: tempDir),
            tokenProvider: { "test-token" }
        )

        let ghost = try await service.fetchEffortStreams(
            effortId: 555,
            segmentId: "olh",
            segmentName: "Old La Honda",
            startOffsetMeters: 120
        )
        XCTAssertEqual(ghost.source, .stravaEffort)
        XCTAssertEqual(ghost.totalDistanceMeters, 360, accuracy: 0.1)
        XCTAssertEqual(ghost.totalElapsedSeconds, 60, accuracy: 0.1)
        XCTAssertEqual(ghost.averagePowerWatts, 270)
        XCTAssertEqual(ghost.startOffsetMeters, 120, accuracy: 0.1)
        XCTAssertEqual(ghost.samples.count, 3)

        // Confirm strict compliance: Strava-derived ghost cannot be exported
        XCTAssertThrowsError(try GhostFileCodec.encode(ghost))
    }

    @MainActor
    func testImportStravaRouteParsesGPXAndAttachesSegments() async throws {
        let gpx = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1">
          <trk>
            <name>Strava Loop</name>
            <trkseg>
              <trkpt lat="37.3800" lon="-122.2600"><ele>100</ele></trkpt>
              <trkpt lat="37.3850" lon="-122.2600"><ele>130</ele></trkpt>
              <trkpt lat="37.3900" lon="-122.2600"><ele>165</ele></trkpt>
              <trkpt lat="37.3950" lon="-122.2600"><ele>200</ele></trkpt>
            </trkseg>
          </trk>
        </gpx>
        """
        let routeDetailJSON = """
        {
          "id": 777,
          "name": "Peninsula Morning Climb",
          "description": "Imported test route.",
          "distance": 1670.0,
          "elevation_gain": 100.0,
          "segments": [
            {
              "id": 1001,
              "name": "Lower Pitch",
              "distance": 555.0,
              "average_grade": 6.0,
              "total_elevation_gain": 35.0,
              "climb_category": 1,
              "start_latlng": [37.3850, -122.2600],
              "end_latlng": [37.3900, -122.2600]
            }
          ]
        }
        """

        MockStravaURLProtocol.handler = { req in
            let urlStr = req.url!.absoluteString
            let resp = HTTPURLResponse(url: req.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
            if urlStr.contains("/export_gpx") {
                return (resp, Data(gpx.utf8))
            }
            return (resp, Data(routeDetailJSON.utf8))
        }

        let service = StravaService(
            session: makeMockSession(),
            cache: StravaSegmentCache(directoryURL: tempDir),
            tokenProvider: { "test-token" }
        )

        let imported = try await service.importStravaRoute(id: 777)
        XCTAssertEqual(imported.route.id, "strava_route_777")
        XCTAssertEqual(imported.route.name, "Peninsula Morning Climb")
        XCTAssertTrue(imported.route.isCustom)
        XCTAssertGreaterThan(imported.route.totalDistanceMeters, 1500)
        XCTAssertEqual(imported.matchedSegments.count, 1)
        XCTAssertEqual(imported.matchedSegments[0].stravaSegmentId, 1001)
        XCTAssertEqual(imported.matchedSegments[0].source, .stravaRoute)
    }

    func testScopeUpgradeDetection() {
        XCTAssertFalse(StravaService.scopeSatisfiesRequired(nil))
        XCTAssertFalse(StravaService.scopeSatisfiesRequired("read,activity:write"))
        XCTAssertTrue(StravaService.scopeSatisfiesRequired("read,read_all,profile:read_all,activity:read_all,activity:write"))
        XCTAssertTrue(StravaService.scopeSatisfiesRequired(StravaService.oauthScope))
    }
}
