import Foundation
import CoreLocation

enum SegmentSource: String, Codable, Sendable, Equatable {
    case bundled
    case stravaStarred
    case stravaRoute
    case custom
}

struct BundledSegmentCatalog: Codable, Sendable, Equatable {
    let version: Int
    let generatedAt: String
    let segments: [RouteSegment]
}

struct RouteSegment: Identifiable, Codable, Sendable, Equatable {
    let id: String
    let routeId: String
    let stravaSegmentId: Int64?
    let name: String
    let startDistanceMeters: Double
    let endDistanceMeters: Double
    let distanceMeters: Double
    let averageGradePercent: Double
    let elevationGainMeters: Double
    /// Climb category: 0 = uncategorized/flat, 1..4 = Cat 1..4, 5 = HC.
    let climbCategory: Int
    let startLatitude: Double
    let startLongitude: Double
    let endLatitude: Double
    let endLongitude: Double
    let verifiedStravaId: Bool

    // Optional enriched metadata populated from Strava API v3 (cached 7 days max)
    var source: SegmentSource
    var prElapsedSeconds: Double?
    var prDate: String?
    var prActivityId: Int64?
    var effortCount: Int?
    var komElapsedSeconds: Double?
    var qomElapsedSeconds: Double?
    var komDisplayText: String?
    var qomDisplayText: String?
    var localLegendTitle: String?
    var isStarred: Bool
    var polyline: String?

    init(
        id: String,
        routeId: String,
        stravaSegmentId: Int64? = nil,
        name: String,
        startDistanceMeters: Double,
        endDistanceMeters: Double,
        distanceMeters: Double,
        averageGradePercent: Double,
        elevationGainMeters: Double,
        climbCategory: Int = 0,
        startLatitude: Double,
        startLongitude: Double,
        endLatitude: Double,
        endLongitude: Double,
        verifiedStravaId: Bool = false,
        source: SegmentSource = .bundled,
        prElapsedSeconds: Double? = nil,
        prDate: String? = nil,
        prActivityId: Int64? = nil,
        effortCount: Int? = nil,
        komElapsedSeconds: Double? = nil,
        qomElapsedSeconds: Double? = nil,
        komDisplayText: String? = nil,
        qomDisplayText: String? = nil,
        localLegendTitle: String? = nil,
        isStarred: Bool = false,
        polyline: String? = nil
    ) {
        self.id = id
        self.routeId = routeId
        self.stravaSegmentId = stravaSegmentId
        self.name = name
        self.startDistanceMeters = startDistanceMeters
        self.endDistanceMeters = endDistanceMeters
        self.distanceMeters = distanceMeters
        self.averageGradePercent = averageGradePercent
        self.elevationGainMeters = elevationGainMeters
        self.climbCategory = climbCategory
        self.startLatitude = startLatitude
        self.startLongitude = startLongitude
        self.endLatitude = endLatitude
        self.endLongitude = endLongitude
        self.verifiedStravaId = verifiedStravaId
        self.source = source
        self.prElapsedSeconds = prElapsedSeconds
        self.prDate = prDate
        self.prActivityId = prActivityId
        self.effortCount = effortCount
        self.komElapsedSeconds = komElapsedSeconds
        self.qomElapsedSeconds = qomElapsedSeconds
        self.komDisplayText = komDisplayText
        self.qomDisplayText = qomDisplayText
        self.localLegendTitle = localLegendTitle
        self.isStarred = isStarred
        self.polyline = polyline
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        routeId = try container.decode(String.self, forKey: .routeId)
        stravaSegmentId = try container.decodeIfPresent(Int64.self, forKey: .stravaSegmentId)
        name = try container.decode(String.self, forKey: .name)
        startDistanceMeters = try container.decode(Double.self, forKey: .startDistanceMeters)
        endDistanceMeters = try container.decode(Double.self, forKey: .endDistanceMeters)
        distanceMeters = try container.decode(Double.self, forKey: .distanceMeters)
        averageGradePercent = try container.decode(Double.self, forKey: .averageGradePercent)
        elevationGainMeters = try container.decode(Double.self, forKey: .elevationGainMeters)
        climbCategory = try container.decodeIfPresent(Int.self, forKey: .climbCategory) ?? 0
        startLatitude = try container.decode(Double.self, forKey: .startLatitude)
        startLongitude = try container.decode(Double.self, forKey: .startLongitude)
        endLatitude = try container.decode(Double.self, forKey: .endLatitude)
        endLongitude = try container.decode(Double.self, forKey: .endLongitude)
        verifiedStravaId = try container.decodeIfPresent(Bool.self, forKey: .verifiedStravaId) ?? false
        source = try container.decodeIfPresent(SegmentSource.self, forKey: .source) ?? .bundled
        prElapsedSeconds = try container.decodeIfPresent(Double.self, forKey: .prElapsedSeconds)
        prDate = try container.decodeIfPresent(String.self, forKey: .prDate)
        prActivityId = try container.decodeIfPresent(Int64.self, forKey: .prActivityId)
        effortCount = try container.decodeIfPresent(Int.self, forKey: .effortCount)
        komElapsedSeconds = try container.decodeIfPresent(Double.self, forKey: .komElapsedSeconds)
        qomElapsedSeconds = try container.decodeIfPresent(Double.self, forKey: .qomElapsedSeconds)
        komDisplayText = try container.decodeIfPresent(String.self, forKey: .komDisplayText)
        qomDisplayText = try container.decodeIfPresent(String.self, forKey: .qomDisplayText)
        localLegendTitle = try container.decodeIfPresent(String.self, forKey: .localLegendTitle)
        isStarred = try container.decodeIfPresent(Bool.self, forKey: .isStarred) ?? false
        polyline = try container.decodeIfPresent(String.self, forKey: .polyline)
    }

    var startCoordinate: CLLocationCoordinate2D {
        CLLocationCoordinate2D(latitude: startLatitude, longitude: startLongitude)
    }

    var endCoordinate: CLLocationCoordinate2D {
        CLLocationCoordinate2D(latitude: endLatitude, longitude: endLongitude)
    }

    var climbCategoryBadge: String {
        switch climbCategory {
        case 5: return "HC"
        case 4: return "Cat 1"
        case 3: return "Cat 2"
        case 2: return "Cat 3"
        case 1: return "Cat 4"
        default: return averageGradePercent >= 2.0 ? "Climb" : "Flat"
        }
    }

    var stravaLeaderboardAppURL: URL? {
        guard let stravaSegmentId else { return nil }
        return SegmentEngine.stravaLeaderboardAppURL(segmentId: stravaSegmentId)
    }

    var stravaLeaderboardWebURL: URL? {
        guard let stravaSegmentId else { return nil }
        return SegmentEngine.stravaLeaderboardWebURL(segmentId: stravaSegmentId)
    }
}

struct CompletedSegmentEffort: Identifiable, Codable, Sendable, Equatable {
    let id: UUID
    let segmentId: String
    let stravaSegmentId: Int64?
    let segmentName: String
    let elapsedSeconds: Double
    let distanceMeters: Double
    let averagePowerWatts: Int?
    let maxPowerWatts: Int?
    let averageHeartRateBPM: Int?
    let averageSpeedMPS: Double
    let prElapsedSeconds: Double?
    let komElapsedSeconds: Double?
    /// Positive = faster than PR.
    let deltaVsPRSeconds: Double?
    /// Positive = faster than KOM.
    let deltaVsKOMSeconds: Double?
    /// Positive = beat ghost.
    let ghostDeltaSeconds: Double?
    let completedAt: Date

    init(
        id: UUID = UUID(),
        segmentId: String,
        stravaSegmentId: Int64? = nil,
        segmentName: String,
        elapsedSeconds: Double,
        distanceMeters: Double,
        averagePowerWatts: Int? = nil,
        maxPowerWatts: Int? = nil,
        averageHeartRateBPM: Int? = nil,
        averageSpeedMPS: Double,
        prElapsedSeconds: Double? = nil,
        komElapsedSeconds: Double? = nil,
        deltaVsPRSeconds: Double? = nil,
        deltaVsKOMSeconds: Double? = nil,
        ghostDeltaSeconds: Double? = nil,
        completedAt: Date = Date()
    ) {
        self.id = id
        self.segmentId = segmentId
        self.stravaSegmentId = stravaSegmentId
        self.segmentName = segmentName
        self.elapsedSeconds = elapsedSeconds
        self.distanceMeters = distanceMeters
        self.averagePowerWatts = averagePowerWatts
        self.maxPowerWatts = maxPowerWatts
        self.averageHeartRateBPM = averageHeartRateBPM
        self.averageSpeedMPS = averageSpeedMPS
        self.prElapsedSeconds = prElapsedSeconds
        self.komElapsedSeconds = komElapsedSeconds
        self.deltaVsPRSeconds = deltaVsPRSeconds
        self.deltaVsKOMSeconds = deltaVsKOMSeconds
        self.ghostDeltaSeconds = ghostDeltaSeconds
        self.completedAt = completedAt
    }

    var isNewPR: Bool {
        if let delta = deltaVsPRSeconds { return delta > 0 }
        return false
    }

    var formattedElapsed: String {
        RideRecord.formatDuration(elapsedSeconds)
    }

    var stravaLeaderboardAppURL: URL? {
        guard let stravaSegmentId else { return nil }
        return SegmentEngine.stravaLeaderboardAppURL(segmentId: stravaSegmentId)
    }

    var stravaLeaderboardWebURL: URL? {
        guard let stravaSegmentId else { return nil }
        return SegmentEngine.stravaLeaderboardWebURL(segmentId: stravaSegmentId)
    }
}

enum SegmentLivePhase: Equatable, Sendable {
    case idle
    case approaching(segment: RouteSegment, distanceToStartMeters: Double)
    case active(
        segment: RouteSegment,
        elapsedSeconds: Double,
        remainingMeters: Double,
        progressFraction: Double,
        ghostState: GhostLiveState?,
        estimatedFinishSeconds: Double,
        requiredWattsToBeatGhost: Int?
    )
    case completed(effort: CompletedSegmentEffort)
}
