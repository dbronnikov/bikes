import Foundation
import AuthenticationServices
#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

enum StravaError: LocalizedError, Equatable {
    case missingCredentials
    case cancelled
    case oauthFailed(String)
    case notConnected
    case uploadFailed(String)
    case pollingTimeout
    case subscriptionRequired
    case scopeUpgradeRequired
    case httpError(statusCode: Int, message: String)
    case decodingFailed(String)
    case routeImportFailed(String)

    var errorDescription: String? {
        switch self {
        case .missingCredentials:
            return "Enter your Strava API Client ID and Client Secret in Settings first."
        case .cancelled:
            return "Strava sign-in was cancelled."
        case .oauthFailed(let msg):
            return "Strava authorization failed: \(msg)"
        case .notConnected:
            return "Connect your Strava account in Settings first."
        case .uploadFailed(let msg):
            return "Strava upload failed: \(msg)"
        case .pollingTimeout:
            return "Strava is still processing this ride. Check your Strava feed in a moment."
        case .subscriptionRequired:
            return "A Strava subscription is required to access detailed segment efforts and streams."
        case .scopeUpgradeRequired:
            return "Upgrade Strava permissions in Settings to load segments and routes."
        case .httpError(let code, let msg):
            return "Strava API error (\(code)): \(msg)"
        case .decodingFailed(let msg):
            return "Could not decode Strava response: \(msg)"
        case .routeImportFailed(let msg):
            return "Could not import Strava route: \(msg)"
        }
    }
}

// MARK: - Strava API v3 Models

struct StravaMap: Codable, Sendable, Equatable {
    let id: String?
    let polyline: String?
    let summary_polyline: String?
}

struct StravaAthleteSegmentStats: Codable, Sendable, Equatable {
    let pr_elapsed_time: Int?
    let pr_date: String?
    let pr_activity_id: Int64?
    let effort_count: Int?
}

struct StravaSegmentXoms: Codable, Sendable, Equatable {
    let kom: String?
    let qom: String?
    let overall: String?
    let destination: StravaSegmentXomDestination?
}

struct StravaSegmentXomDestination: Codable, Sendable, Equatable {
    let href: String?
    let type: String?
    let name: String?
}

struct StravaLocalLegend: Codable, Sendable, Equatable {
    let athlete_id: Int64?
    let title: String?
    let profile: String?
    let effort_description: String?
    let effort_count: String?
    let destination: String?
}

struct StravaAthleteProfile: Codable, Sendable, Equatable {
    let id: Int64
    let firstname: String?
    let lastname: String?
    let summit: Bool?

    var displayName: String {
        [firstname, lastname].compactMap { $0 }.joined(separator: " ").trimmingCharacters(in: .whitespaces)
    }
}

struct StravaSummarySegment: Codable, Sendable, Equatable, Identifiable {
    let id: Int64
    let name: String
    let activity_type: String?
    let distance: Double?
    let average_grade: Double?
    let maximum_grade: Double?
    let elevation_high: Double?
    let elevation_low: Double?
    let total_elevation_gain: Double?
    let climb_category: Int?
    let start_latlng: [Double]?
    let end_latlng: [Double]?
    let starred: Bool?
    let map: StravaMap?
    let athlete_segment_stats: StravaAthleteSegmentStats?
}

struct StravaDetailedSegment: Codable, Sendable, Equatable, Identifiable {
    let id: Int64
    let name: String
    let activity_type: String?
    let distance: Double?
    let average_grade: Double?
    let maximum_grade: Double?
    let elevation_high: Double?
    let elevation_low: Double?
    let total_elevation_gain: Double?
    let climb_category: Int?
    let start_latlng: [Double]?
    let end_latlng: [Double]?
    let starred: Bool?
    let effort_count: Int?
    let athlete_count: Int?
    let star_count: Int?
    let map: StravaMap?
    let xoms: StravaSegmentXoms?
    let athlete_segment_stats: StravaAthleteSegmentStats?
    let local_legend: StravaLocalLegend?
}

struct StravaSegmentEffort: Codable, Sendable, Equatable, Identifiable {
    let id: Int64
    let name: String?
    let elapsed_time: Int
    let moving_time: Int?
    let start_date: String?
    let distance: Double?
    let average_watts: Double?
    let average_heartrate: Double?
    let average_cadence: Double?
    let pr_rank: Int?
    let segment: StravaSummarySegment?
}

struct StravaActivityEffortsResponse: Codable, Sendable, Equatable {
    let id: Int64
    let name: String?
    let segment_efforts: [StravaSegmentEffort]?
}

struct StravaRouteSummary: Codable, Sendable, Equatable, Identifiable {
    let id: Int64
    let name: String
    let description: String?
    let distance: Double?
    let elevation_gain: Double?
    let type: Int?
    let sub_type: Int?
    let map: StravaMap?
    let segments: [StravaSummarySegment]?
}

struct StravaRouteDetail: Codable, Sendable, Equatable, Identifiable {
    let id: Int64
    let name: String
    let description: String?
    let distance: Double?
    let elevation_gain: Double?
    let map: StravaMap?
    let segments: [StravaSummarySegment]?
}

struct StravaFloatStream: Codable, Sendable, Equatable {
    let data: [Double]
    let series_type: String?
    let original_size: Int?
    let resolution: String?
}

struct StravaLatLngStream: Codable, Sendable, Equatable {
    let data: [[Double]]
    let series_type: String?
    let original_size: Int?
    let resolution: String?
}

struct StravaSegmentStreams: Codable, Sendable, Equatable {
    let latlng: StravaLatLngStream?
    let distance: StravaFloatStream?
    let altitude: StravaFloatStream?
}

struct StravaEffortStreams: Codable, Sendable, Equatable {
    let time: StravaFloatStream?
    let distance: StravaFloatStream?
    let altitude: StravaFloatStream?
    let watts: StravaFloatStream?
    let heartrate: StravaFloatStream?
    let cadence: StravaFloatStream?
    let velocity_smooth: StravaFloatStream?
}

// MARK: - Strava Service

@MainActor
final class StravaService: NSObject, ObservableObject {
    static let redirectURI = "bayride://bayride.app/strava/callback"
    static let callbackScheme = "bayride"
    static let callbackDomain = "bayride.app"
    nonisolated static let oauthScope = "read,read_all,profile:read_all,activity:read_all,activity:write"
    nonisolated static let requiredReadScopes = ["read_all", "profile:read_all", "activity:read_all"]

    @Published var clientId: String = "" {
        didSet { KeychainHelper.set(clientId.trimmingCharacters(in: .whitespaces), forKey: Keys.clientId) }
    }
    @Published var clientSecret: String = "" {
        didSet { KeychainHelper.set(clientSecret.trimmingCharacters(in: .whitespaces), forKey: Keys.clientSecret) }
    }
    @Published private(set) var isConnected: Bool = false
    @Published private(set) var athleteId: Int64?
    @Published private(set) var athleteName: String?
    @Published private(set) var isSubscriber: Bool = false
    @Published private(set) var grantedScope: String?
    @Published private(set) var needsScopeUpgrade: Bool = false
    @Published private(set) var starredSegments: [StravaSummarySegment] = []
    @Published private(set) var stravaRoutes: [StravaRouteSummary] = []
    @Published private(set) var cachedEntryCount: Int = 0
    @Published private(set) var statusMessage: String = "Not connected"

    let cache: StravaSegmentCache
    private let session: URLSession
    private let baseURL: URL
    private let tokenProvider: (() async throws -> String)?
    private var authSession: ASWebAuthenticationSession?

    private enum Keys {
        static let clientId = "strava.clientId"
        static let clientSecret = "strava.clientSecret"
        static let accessToken = "strava.accessToken"
        static let refreshToken = "strava.refreshToken"
        static let expiresAt = "strava.expiresAt"
        static let athleteName = "strava.athleteName"
        static let athleteId = "strava.athleteId"
        static let isSubscriber = "strava.isSubscriber"
        static let grantedScope = "strava.grantedScope"
    }

    init(
        session: URLSession = .shared,
        cache: StravaSegmentCache = StravaSegmentCache(),
        baseURL: URL = URL(string: "https://www.strava.com/api/v3")!,
        tokenProvider: (() async throws -> String)? = nil
    ) {
        self.session = session
        self.cache = cache
        self.baseURL = baseURL
        self.tokenProvider = tokenProvider
        super.init()

        clientId = KeychainHelper.get(forKey: Keys.clientId) ?? ""
        clientSecret = KeychainHelper.get(forKey: Keys.clientSecret) ?? ""
        athleteName = KeychainHelper.get(forKey: Keys.athleteName)
        athleteId = KeychainHelper.get(forKey: Keys.athleteId).flatMap(Int64.init)
        isSubscriber = KeychainHelper.get(forKey: Keys.isSubscriber) == "true"
        grantedScope = KeychainHelper.get(forKey: Keys.grantedScope)
        let hasToken = KeychainHelper.get(forKey: Keys.refreshToken) != nil
        isConnected = hasToken
        needsScopeUpgrade = hasToken && !Self.scopeSatisfiesRequired(grantedScope)
        cachedEntryCount = cache.cachedEntryCount
        if hasToken {
            statusMessage = athleteName.map { "Connected as \($0)" } ?? "Connected"
        }
    }

    nonisolated static func scopeSatisfiesRequired(_ scope: String?) -> Bool {
        guard let scope, !scope.isEmpty else { return false }
        let parts = Set(
            scope.lowercased()
                .split { $0 == "," || $0 == " " }
                .map(String.init)
        )
        return requiredReadScopes.allSatisfy { parts.contains($0) }
    }

    // MARK: - OAuth

    func connect() async throws {
        let cid = clientId.trimmingCharacters(in: .whitespacesAndNewlines)
        let secret = clientSecret.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cid.isEmpty, !secret.isEmpty else {
            throw StravaError.missingCredentials
        }

        var components = URLComponents(string: "https://www.strava.com/oauth/mobile/authorize")!
        components.queryItems = [
            URLQueryItem(name: "client_id", value: cid),
            URLQueryItem(name: "redirect_uri", value: Self.redirectURI),
            URLQueryItem(name: "response_type", value: "code"),
            URLQueryItem(name: "approval_prompt", value: "auto"),
            URLQueryItem(name: "scope", value: Self.oauthScope)
        ]
        guard let authURL = components.url else {
            throw StravaError.oauthFailed("Invalid authorization URL.")
        }

        let callbackURL: URL = try await withCheckedThrowingContinuation { cont in
            let authSession = ASWebAuthenticationSession(
                url: authURL,
                callbackURLScheme: Self.callbackScheme
            ) { url, error in
                if let error = error as? ASWebAuthenticationSessionError, error.code == .canceledLogin {
                    cont.resume(throwing: StravaError.cancelled)
                    return
                }
                if let error {
                    cont.resume(throwing: StravaError.oauthFailed(error.localizedDescription))
                    return
                }
                guard let url else {
                    cont.resume(throwing: StravaError.oauthFailed("Missing callback URL."))
                    return
                }
                cont.resume(returning: url)
            }
            authSession.presentationContextProvider = self
            authSession.prefersEphemeralWebBrowserSession = false
            self.authSession = authSession
            if !authSession.start() {
                cont.resume(throwing: StravaError.oauthFailed("Unable to launch authentication session."))
            }
        }

        let items = URLComponents(url: callbackURL, resolvingAgainstBaseURL: false)?.queryItems ?? []
        if let err = items.first(where: { $0.name == "error" })?.value {
            throw StravaError.oauthFailed(err)
        }
        guard let code = items.first(where: { $0.name == "code" })?.value, !code.isEmpty else {
            throw StravaError.oauthFailed("Authorization code missing from redirect.")
        }

        let returnedScope = items.first(where: { $0.name == "scope" })?.value
        if let returnedScope, !returnedScope.isEmpty {
            grantedScope = returnedScope
            KeychainHelper.set(returnedScope, forKey: Keys.grantedScope)
        }

        try await exchangeCodeForToken(code: code, clientId: cid, clientSecret: secret)
        needsScopeUpgrade = !Self.scopeSatisfiesRequired(grantedScope)
        _ = try? await fetchAthleteProfile()
    }

    func upgradeScope() async throws {
        try await connect()
    }

    func disconnect() {
        KeychainHelper.delete(forKey: Keys.accessToken)
        KeychainHelper.delete(forKey: Keys.refreshToken)
        KeychainHelper.delete(forKey: Keys.expiresAt)
        KeychainHelper.delete(forKey: Keys.athleteName)
        KeychainHelper.delete(forKey: Keys.athleteId)
        KeychainHelper.delete(forKey: Keys.isSubscriber)
        KeychainHelper.delete(forKey: Keys.grantedScope)
        isConnected = false
        athleteId = nil
        athleteName = nil
        isSubscriber = false
        grantedScope = nil
        needsScopeUpgrade = false
        starredSegments = []
        stravaRoutes = []
        clearCache()
        statusMessage = "Not connected"
    }

    func clearCache() {
        cache.clearAll()
        cachedEntryCount = cache.cachedEntryCount
    }

    func validAccessToken() async throws -> String {
        if let tokenProvider {
            return try await tokenProvider()
        }
        guard let refreshToken = KeychainHelper.get(forKey: Keys.refreshToken), !refreshToken.isEmpty else {
            throw StravaError.notConnected
        }
        let cid = clientId.trimmingCharacters(in: .whitespacesAndNewlines)
        let secret = clientSecret.trimmingCharacters(in: .whitespacesAndNewlines)

        let expiresRaw = KeychainHelper.get(forKey: Keys.expiresAt).flatMap(Double.init) ?? 0
        if let token = KeychainHelper.get(forKey: Keys.accessToken),
           Date().timeIntervalSince1970 < expiresRaw - 120 {
            return token
        }

        guard !cid.isEmpty, !secret.isEmpty else {
            throw StravaError.missingCredentials
        }

        var req = URLRequest(url: URL(string: "https://www.strava.com/oauth/token")!)
        req.httpMethod = "POST"
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        let body = [
            "client_id=\(cid.urlEncoded)",
            "client_secret=\(secret.urlEncoded)",
            "grant_type=refresh_token",
            "refresh_token=\(refreshToken.urlEncoded)"
        ].joined(separator: "&")
        req.httpBody = Data(body.utf8)

        let (data, resp) = try await session.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            let msg = String(data: data, encoding: .utf8) ?? "Token refresh failed"
            throw StravaError.oauthFailed(msg)
        }
        let decoded = try JSONDecoder().decode(StravaTokenResponse.self, from: data)
        persistTokens(decoded)
        return decoded.access_token
    }

    // MARK: - Athlete Profile

    func fetchAthleteProfile() async throws -> StravaAthleteProfile {
        let profile: StravaAthleteProfile = try await getJSON(path: "athlete")
        athleteId = profile.id
        KeychainHelper.set(String(profile.id), forKey: Keys.athleteId)
        if !profile.displayName.isEmpty {
            athleteName = profile.displayName
            KeychainHelper.set(profile.displayName, forKey: Keys.athleteName)
            statusMessage = "Connected as \(profile.displayName)"
        }
        if let summit = profile.summit {
            isSubscriber = summit
            KeychainHelper.set(summit ? "true" : "false", forKey: Keys.isSubscriber)
        }
        return profile
    }

    // MARK: - Segments & Efforts

    func fetchSegmentDetail(id: Int64, forceRefresh: Bool = false) async throws -> StravaDetailedSegment {
        let cacheKey = "segment_detail:\(id)"
        if !forceRefresh, let cached = cache.get(StravaDetailedSegment.self, forKey: cacheKey) {
            cachedEntryCount = cache.cachedEntryCount
            return cached
        }
        let detail: StravaDetailedSegment = try await getJSON(path: "segments/\(id)")
        cache.set(detail, forKey: cacheKey)
        cachedEntryCount = cache.cachedEntryCount
        return detail
    }

    func fetchStarredSegments(forceRefresh: Bool = false) async throws -> [StravaSummarySegment] {
        let cacheKey = "starred_segments"
        if !forceRefresh, let cached = cache.get([StravaSummarySegment].self, forKey: cacheKey) {
            starredSegments = cached
            cachedEntryCount = cache.cachedEntryCount
            return cached
        }
        let list: [StravaSummarySegment] = try await getJSON(
            path: "segments/starred",
            queryItems: [URLQueryItem(name: "per_page", value: "100")]
        )
        starredSegments = list
        cache.set(list, forKey: cacheKey)
        cachedEntryCount = cache.cachedEntryCount
        return list
    }

    func setSegmentStarred(id: Int64, starred: Bool) async throws -> StravaDetailedSegment {
        let token = try await validAccessToken()
        let url = baseURL.appendingPathComponent("segments/\(id)/starred")
        var req = URLRequest(url: url)
        req.httpMethod = "PUT"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        req.httpBody = Data("starred=\(starred ? "true" : "false")".utf8)

        let (data, resp) = try await session.data(for: req)
        try validateResponse(resp, data: data, mapSubscriptionErrors: false)

        let detail = try decodeJSON(StravaDetailedSegment.self, from: data)
        cache.set(detail, forKey: "segment_detail:\(id)")
        cache.remove(forKey: "starred_segments")
        if starred {
            if !starredSegments.contains(where: { $0.id == id }) {
                starredSegments.append(StravaSummarySegment(
                    id: detail.id,
                    name: detail.name,
                    activity_type: detail.activity_type,
                    distance: detail.distance,
                    average_grade: detail.average_grade,
                    maximum_grade: detail.maximum_grade,
                    elevation_high: detail.elevation_high,
                    elevation_low: detail.elevation_low,
                    total_elevation_gain: detail.total_elevation_gain,
                    climb_category: detail.climb_category,
                    start_latlng: detail.start_latlng,
                    end_latlng: detail.end_latlng,
                    starred: true,
                    map: detail.map,
                    athlete_segment_stats: detail.athlete_segment_stats
                ))
            }
        } else {
            starredSegments.removeAll { $0.id == id }
        }
        cachedEntryCount = cache.cachedEntryCount
        return detail
    }

    func fetchSegmentStreams(segmentId: Int64, forceRefresh: Bool = false) async throws -> StravaSegmentStreams {
        let cacheKey = "segment_streams:\(segmentId)"
        if !forceRefresh, let cached = cache.get(StravaSegmentStreams.self, forKey: cacheKey) {
            cachedEntryCount = cache.cachedEntryCount
            return cached
        }
        let streams: StravaSegmentStreams = try await getJSON(
            path: "segments/\(segmentId)/streams",
            queryItems: [
                URLQueryItem(name: "keys", value: "latlng,distance,altitude"),
                URLQueryItem(name: "key_by_type", value: "true")
            ]
        )
        cache.set(streams, forKey: cacheKey)
        cachedEntryCount = cache.cachedEntryCount
        return streams
    }

    func fetchSegmentEfforts(segmentId: Int64) async throws -> [StravaSegmentEffort] {
        try await getJSON(
            path: "segment_efforts",
            queryItems: [URLQueryItem(name: "segment_id", value: String(segmentId))],
            mapSubscriptionErrors: true
        )
    }

    func fetchEffortStreams(
        effortId: Int64,
        segmentId: String? = nil,
        segmentName: String? = nil,
        startOffsetMeters: Double = 0.0,
        forceRefresh: Bool = false
    ) async throws -> GhostTrack {
        let cacheKey = "effort_streams:\(effortId)"
        let streams: StravaEffortStreams
        if !forceRefresh, let cached = cache.get(StravaEffortStreams.self, forKey: cacheKey) {
            streams = cached
        } else {
            streams = try await getJSON(
                path: "segment_efforts/\(effortId)/streams",
                queryItems: [
                    URLQueryItem(name: "keys", value: "time,distance,altitude,watts,heartrate,cadence,velocity_smooth"),
                    URLQueryItem(name: "key_by_type", value: "true")
                ],
                mapSubscriptionErrors: true
            )
            cache.set(streams, forKey: cacheKey)
        }
        cachedEntryCount = cache.cachedEntryCount

        guard let distances = streams.distance?.data,
              let times = streams.time?.data,
              let ghost = GhostEngine.fromSegmentEffort(
                effortId: effortId,
                segmentId: segmentId,
                segmentName: segmentName,
                distances: distances,
                times: times,
                watts: streams.watts?.data.map { Int($0.rounded()) },
                altitudes: streams.altitude?.data,
                velocities: streams.velocity_smooth?.data,
                startOffsetMeters: startOffsetMeters
              ) else {
            throw StravaError.decodingFailed("Effort stream missing required distance or time series.")
        }
        return ghost
    }

    func fetchActivitySegmentEfforts(activityId: Int64) async throws -> [StravaSegmentEffort] {
        let response: StravaActivityEffortsResponse = try await getJSON(
            path: "activities/\(activityId)",
            queryItems: [URLQueryItem(name: "include_all_efforts", value: "true")]
        )
        return response.segment_efforts ?? []
    }

    // MARK: - Routes

    func fetchAthleteRoutes(forceRefresh: Bool = false) async throws -> [StravaRouteSummary] {
        let resolvedAthleteId: Int64
        if let existing = athleteId {
            resolvedAthleteId = existing
        } else {
            resolvedAthleteId = try await fetchAthleteProfile().id
        }

        let cacheKey = "athlete_routes:\(resolvedAthleteId)"
        if !forceRefresh, let cached = cache.get([StravaRouteSummary].self, forKey: cacheKey) {
            stravaRoutes = cached
            cachedEntryCount = cache.cachedEntryCount
            return cached
        }
        let routes: [StravaRouteSummary] = try await getJSON(
            path: "athletes/\(resolvedAthleteId)/routes",
            queryItems: [URLQueryItem(name: "per_page", value: "50")]
        )
        stravaRoutes = routes
        cache.set(routes, forKey: cacheKey)
        cachedEntryCount = cache.cachedEntryCount
        return routes
    }

    func fetchRouteDetail(id: Int64, forceRefresh: Bool = false) async throws -> StravaRouteDetail {
        let cacheKey = "route_detail:\(id)"
        if !forceRefresh, let cached = cache.get(StravaRouteDetail.self, forKey: cacheKey) {
            cachedEntryCount = cache.cachedEntryCount
            return cached
        }
        let detail: StravaRouteDetail = try await getJSON(path: "routes/\(id)")
        cache.set(detail, forKey: cacheKey)
        cachedEntryCount = cache.cachedEntryCount
        return detail
    }

    func importStravaRoute(id: Int64) async throws -> (route: TrailRoute, matchedSegments: [RouteSegment]) {
        let token = try await validAccessToken()
        let gpxURL = baseURL.appendingPathComponent("routes/\(id)/export_gpx")
        var req = URLRequest(url: gpxURL)
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")

        let (gpxData, resp) = try await session.data(for: req)
        try validateResponse(resp, data: gpxData, mapSubscriptionErrors: false)

        let parsed: TrailRoute
        do {
            parsed = try GPXParser.parse(data: gpxData, fallbackName: "Strava Route \(id)")
        } catch {
            throw StravaError.routeImportFailed(error.localizedDescription)
        }

        let detail = try? await fetchRouteDetail(id: id)
        let routeName = detail?.name.trimmingCharacters(in: .whitespacesAndNewlines)
        let finalRoute = TrailRoute(
            id: "strava_route_\(id)",
            name: (routeName?.isEmpty == false ? routeName! : parsed.name),
            region: "Strava Route",
            subtitle: parsed.subtitle,
            description: detail?.description ?? "Imported from your Strava Routes.",
            difficulty: parsed.difficulty,
            surfaceType: parsed.surfaceType,
            elevationSource: "Strava GPX",
            totalDistanceMeters: parsed.totalDistanceMeters,
            totalElevationGainMeters: parsed.totalElevationGainMeters,
            totalElevationLossMeters: parsed.totalElevationLossMeters,
            maxGradePercent: parsed.maxGradePercent,
            averageGradePercent: parsed.averageGradePercent,
            isCustom: true,
            points: parsed.points
        )

        let matchedSegments: [RouteSegment]
        if let detail {
            matchedSegments = SegmentEngine.matchStravaRouteSegments(detail, onto: finalRoute)
        } else {
            matchedSegments = []
        }
        return (finalRoute, matchedSegments)
    }

    // MARK: - Activity Upload

    func uploadRide(_ ride: RideRecord, fitData: Data, sportType: String = "VirtualRide") async throws -> Int64 {
        let token = try await validAccessToken()
        let boundary = "Boundary-\(UUID().uuidString)"
        var body = Data()

        func appendField(_ name: String, value: String) {
            body.append(Data("--\(boundary)\r\n".utf8))
            body.append(Data("Content-Disposition: form-data; name=\"\(name)\"\r\n\r\n".utf8))
            body.append(Data("\(value)\r\n".utf8))
        }

        let rideTitle: String
        if let workout = ride.workoutName {
            rideTitle = "BayRide: \(ride.routeName) • \(workout)"
        } else {
            rideTitle = "BayRide: \(ride.routeName)"
        }
        let deviceDesc = ride.primaryDeviceName ?? (ride.usedSimulator ? "BayRide Virtual Simulator" : "Smart Bike / Trainer")
        let desc = "Ridden on \(deviceDesc) via BayRide. NP \(ride.normalizedPowerWatts)W • TSS \(Int(ride.tss.rounded()))"

        appendField("data_type", value: "fit")
        appendField("sport_type", value: sportType)
        appendField("trainer", value: "0") // Ensures Strava renders the Bay Area GPS map
        appendField("name", value: rideTitle)
        appendField("description", value: desc)
        appendField("external_id", value: "bayride-\(ride.id.uuidString).fit")

        body.append(Data("--\(boundary)\r\n".utf8))
        body.append(Data("Content-Disposition: form-data; name=\"file\"; filename=\"bayride-\(ride.id.uuidString).fit\"\r\n".utf8))
        body.append(Data("Content-Type: application/octet-stream\r\n\r\n".utf8))
        body.append(fitData)
        body.append(Data("\r\n--\(boundary)--\r\n".utf8))

        var req = URLRequest(url: baseURL.appendingPathComponent("uploads"))
        req.httpMethod = "POST"
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.setValue("multipart/form-data; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
        req.httpBody = body

        let (data, resp) = try await session.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            let msg = String(data: data, encoding: .utf8) ?? "HTTP error"
            throw StravaError.uploadFailed(msg)
        }

        var status = try JSONDecoder().decode(StravaUploadResponse.self, from: data)
        if let err = status.error, !err.isEmpty {
            throw StravaError.uploadFailed(err)
        }
        if let actId = status.activity_id {
            return actId
        }

        let uploadId = status.id
        for _ in 0..<15 {
            try await Task.sleep(nanoseconds: 2_000_000_000)
            var pollReq = URLRequest(url: baseURL.appendingPathComponent("uploads/\(uploadId)"))
            pollReq.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
            let (pollData, pollResp) = try await session.data(for: pollReq)
            guard let pollHttp = pollResp as? HTTPURLResponse, (200..<300).contains(pollHttp.statusCode) else {
                continue
            }
            status = try JSONDecoder().decode(StravaUploadResponse.self, from: pollData)
            if let err = status.error, !err.isEmpty {
                throw StravaError.uploadFailed(err)
            }
            if let actId = status.activity_id {
                return actId
            }
        }
        throw StravaError.pollingTimeout
    }

    // MARK: - Networking Helpers

    private func getJSON<T: Decodable>(
        path: String,
        queryItems: [URLQueryItem] = [],
        mapSubscriptionErrors: Bool = false
    ) async throws -> T {
        let token = try await validAccessToken()
        var components = URLComponents(url: baseURL.appendingPathComponent(path), resolvingAgainstBaseURL: false)!
        if !queryItems.isEmpty {
            components.queryItems = queryItems
        }
        guard let url = components.url else {
            throw StravaError.httpError(statusCode: 0, message: "Invalid URL for \(path)")
        }
        var req = URLRequest(url: url)
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")

        let (data, resp) = try await session.data(for: req)
        try validateResponse(resp, data: data, mapSubscriptionErrors: mapSubscriptionErrors)
        return try decodeJSON(T.self, from: data)
    }

    private func validateResponse(
        _ resp: URLResponse,
        data: Data,
        mapSubscriptionErrors: Bool
    ) throws {
        guard let http = resp as? HTTPURLResponse else {
            throw StravaError.httpError(statusCode: 0, message: "Invalid HTTP response.")
        }
        if (200..<300).contains(http.statusCode) {
            return
        }
        if mapSubscriptionErrors && (http.statusCode == 402 || http.statusCode == 403) {
            throw StravaError.subscriptionRequired
        }
        let body = String(data: data, encoding: .utf8) ?? ""
        throw StravaError.httpError(statusCode: http.statusCode, message: body)
    }

    private func decodeJSON<T: Decodable>(_ type: T.Type, from data: Data) throws -> T {
        do {
            return try JSONDecoder().decode(type, from: data)
        } catch {
            throw StravaError.decodingFailed(error.localizedDescription)
        }
    }

    private func exchangeCodeForToken(code: String, clientId: String, clientSecret: String) async throws {
        var req = URLRequest(url: URL(string: "https://www.strava.com/oauth/token")!)
        req.httpMethod = "POST"
        req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        let body = [
            "client_id=\(clientId.urlEncoded)",
            "client_secret=\(clientSecret.urlEncoded)",
            "code=\(code.urlEncoded)",
            "grant_type=authorization_code"
        ].joined(separator: "&")
        req.httpBody = Data(body.utf8)

        let (data, resp) = try await session.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            let msg = String(data: data, encoding: .utf8) ?? "Token exchange failed"
            throw StravaError.oauthFailed(msg)
        }
        let decoded = try JSONDecoder().decode(StravaTokenResponse.self, from: data)
        persistTokens(decoded)
    }

    private func persistTokens(_ response: StravaTokenResponse) {
        KeychainHelper.set(response.access_token, forKey: Keys.accessToken)
        KeychainHelper.set(response.refresh_token, forKey: Keys.refreshToken)
        KeychainHelper.set(String(response.expires_at), forKey: Keys.expiresAt)
        if let athlete = response.athlete {
            if let id = athlete.id {
                athleteId = id
                KeychainHelper.set(String(id), forKey: Keys.athleteId)
            }
            if let summit = athlete.summit {
                isSubscriber = summit
                KeychainHelper.set(summit ? "true" : "false", forKey: Keys.isSubscriber)
            }
            let full = [athlete.firstname, athlete.lastname].compactMap { $0 }.joined(separator: " ").trimmingCharacters(in: .whitespaces)
            if !full.isEmpty {
                athleteName = full
                KeychainHelper.set(full, forKey: Keys.athleteName)
            }
        }
        isConnected = true
        needsScopeUpgrade = !Self.scopeSatisfiesRequired(grantedScope)
        statusMessage = athleteName.map { "Connected as \($0)" } ?? "Connected"
    }
}

extension StravaService: ASWebAuthenticationPresentationContextProviding {
    nonisolated func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        MainActor.assumeIsolated {
            #if os(macOS)
            return NSApp.keyWindow ?? NSApp.mainWindow ?? NSApp.windows.first ?? ASPresentationAnchor()
            #else
            let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            if let window = scenes.flatMap(\.windows).first(where: \.isKeyWindow) {
                return window
            }
            return scenes.first?.windows.first ?? ASPresentationAnchor()
            #endif
        }
    }
}

private struct StravaAthlete: Codable {
    let id: Int64?
    let firstname: String?
    let lastname: String?
    let summit: Bool?
}

private struct StravaTokenResponse: Codable {
    let access_token: String
    let refresh_token: String
    let expires_at: TimeInterval
    let athlete: StravaAthlete?
}

private struct StravaUploadResponse: Codable {
    let id: Int64
    let error: String?
    let status: String?
    let activity_id: Int64?
}

private extension String {
    var urlEncoded: String {
        addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed.subtracting(CharacterSet(charactersIn: "&+=?"))) ?? self
    }
}
