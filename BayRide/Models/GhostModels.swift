import Foundation
import CoreLocation

enum GhostSource: String, Codable, Sendable, Equatable {
    case localHistory
    case stravaEffort
    case physicsTargetTime
    case physicsTargetWkg
    case importedFile

    var displayName: String {
        switch self {
        case .localHistory: return "Local Ride"
        case .stravaEffort: return "Strava Effort"
        case .physicsTargetTime: return "Target Time"
        case .physicsTargetWkg: return "W/kg Pacer"
        case .importedFile: return "Imported Ghost"
        }
    }

    var iconName: String {
        switch self {
        case .localHistory: return "clock.arrow.circlepath"
        case .stravaEffort: return "flame.fill"
        case .physicsTargetTime: return "stopwatch.fill"
        case .physicsTargetWkg: return "bolt.fill"
        case .importedFile: return "square.and.arrow.down.fill"
        }
    }

    /// Strict compliance: only locally recorded BayRide rides may be exported as `.bayride-ghost`.
    var isExportable: Bool {
        self == .localHistory
    }
}

struct GhostSample: Codable, Sendable, Equatable {
    let distanceMeters: Double
    let elapsedSeconds: Double
    let powerWatts: Int?
    let speedMPS: Double
    let elevationMeters: Double
}

struct GhostTrack: Identifiable, Codable, Sendable, Equatable {
    let id: String
    let name: String
    let source: GhostSource
    let routeId: String?
    let routeName: String?
    let segmentId: String?
    let segmentName: String?
    let createdAt: Date
    let totalDistanceMeters: Double
    let totalElapsedSeconds: Double
    let averagePowerWatts: Int?
    let samples: [GhostSample]
    /// Distance offset along the active TrailRoute (non-zero when racing a segment ghost on a full route).
    var startOffsetMeters: Double

    init(
        id: String,
        name: String,
        source: GhostSource,
        routeId: String? = nil,
        routeName: String? = nil,
        segmentId: String? = nil,
        segmentName: String? = nil,
        createdAt: Date = Date(),
        totalDistanceMeters: Double,
        totalElapsedSeconds: Double,
        averagePowerWatts: Int? = nil,
        samples: [GhostSample],
        startOffsetMeters: Double = 0.0
    ) {
        self.id = id
        self.name = name
        self.source = source
        self.routeId = routeId
        self.routeName = routeName
        self.segmentId = segmentId
        self.segmentName = segmentName
        self.createdAt = createdAt
        self.totalDistanceMeters = totalDistanceMeters
        self.totalElapsedSeconds = totalElapsedSeconds
        self.averagePowerWatts = averagePowerWatts
        self.samples = samples
        self.startOffsetMeters = startOffsetMeters
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        name = try container.decode(String.self, forKey: .name)
        source = try container.decode(GhostSource.self, forKey: .source)
        routeId = try container.decodeIfPresent(String.self, forKey: .routeId)
        routeName = try container.decodeIfPresent(String.self, forKey: .routeName)
        segmentId = try container.decodeIfPresent(String.self, forKey: .segmentId)
        segmentName = try container.decodeIfPresent(String.self, forKey: .segmentName)
        createdAt = try container.decodeIfPresent(Date.self, forKey: .createdAt) ?? Date()
        totalDistanceMeters = try container.decode(Double.self, forKey: .totalDistanceMeters)
        totalElapsedSeconds = try container.decode(Double.self, forKey: .totalElapsedSeconds)
        averagePowerWatts = try container.decodeIfPresent(Int.self, forKey: .averagePowerWatts)
        samples = try container.decode([GhostSample].self, forKey: .samples)
        startOffsetMeters = try container.decodeIfPresent(Double.self, forKey: .startOffsetMeters) ?? 0.0
    }

    var isExportable: Bool {
        source.isExportable
    }

    var formattedTime: String {
        RideRecord.formatDuration(totalElapsedSeconds)
    }
}

struct GhostLiveState: Sendable, Equatable {
    let ghostDistanceMeters: Double
    let ghostCoordinate: CLLocationCoordinate2D
    let ghostHeadingDegrees: Double
    let ghostProgressFraction: Double
    /// Positive = rider ahead of ghost (faster). Negative = rider behind ghost.
    let deltaSeconds: Double
    /// Positive = rider ahead of ghost in meters. Negative = rider behind ghost.
    let deltaMeters: Double
    let ghostPowerWatts: Int?
    let ghostSpeedMPS: Double
    let estimatedFinishSeconds: Double
    let isFinished: Bool

    var isAhead: Bool {
        deltaMeters >= 0
    }

    var formattedDeltaSeconds: String {
        Self.formatSignedDuration(deltaSeconds)
    }

    var formattedDeltaMeters: String {
        let sign = deltaMeters >= 0 ? "+" : "-"
        return String(format: "%@%.0fm", sign, abs(deltaMeters))
    }

    static func formatSignedDuration(_ seconds: Double) -> String {
        let sign = seconds >= 0 ? "+" : "-"
        let absVal = Int(abs(seconds).rounded())
        let m = absVal / 60
        let s = absVal % 60
        return String(format: "%@%d:%02d", sign, m, s)
    }

    static func == (lhs: GhostLiveState, rhs: GhostLiveState) -> Bool {
        lhs.ghostDistanceMeters == rhs.ghostDistanceMeters &&
        lhs.ghostCoordinate.latitude == rhs.ghostCoordinate.latitude &&
        lhs.ghostCoordinate.longitude == rhs.ghostCoordinate.longitude &&
        lhs.ghostHeadingDegrees == rhs.ghostHeadingDegrees &&
        lhs.ghostProgressFraction == rhs.ghostProgressFraction &&
        lhs.deltaSeconds == rhs.deltaSeconds &&
        lhs.deltaMeters == rhs.deltaMeters &&
        lhs.ghostPowerWatts == rhs.ghostPowerWatts &&
        lhs.ghostSpeedMPS == rhs.ghostSpeedMPS &&
        lhs.estimatedFinishSeconds == rhs.estimatedFinishSeconds &&
        lhs.isFinished == rhs.isFinished
    }
}

struct GhostRaceSummary: Codable, Sendable, Equatable {
    let ghostId: String
    let ghostName: String
    let ghostSource: GhostSource
    let ghostTotalSeconds: Double
    let riderTotalSeconds: Double
    /// Positive = rider finished faster than ghost.
    let deltaSeconds: Double
    let didWin: Bool
    let averageGhostPowerWatts: Int?

    var formattedDelta: String {
        GhostLiveState.formatSignedDuration(deltaSeconds)
    }
}

struct BayRideGhostFile: Codable, Sendable, Equatable {
    static let currentFormat = "bayride-ghost-v1"

    let format: String
    let id: String
    let name: String
    let source: GhostSource
    let routeId: String?
    let routeName: String?
    let segmentId: String?
    let segmentName: String?
    let createdAt: Date
    let totalDistanceMeters: Double
    let totalElapsedSeconds: Double
    let averagePowerWatts: Int?
    let samples: [GhostSample]
}
