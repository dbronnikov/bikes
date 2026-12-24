import Foundation
import CoreLocation
import MapKit
import SwiftUI

enum SurfaceType: String, Codable, CaseIterable, Identifiable, Sendable {
    case pavedSmooth
    case pavedRough
    case gravel
    case dirt

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .pavedSmooth: return "Smooth Asphalt"
        case .pavedRough: return "Rough Pavement"
        case .gravel: return "Gravel"
        case .dirt: return "Dirt Trail"
        }
    }

    var shortName: String {
        switch self {
        case .pavedSmooth: return "Paved"
        case .pavedRough: return "Rough"
        case .gravel: return "Gravel"
        case .dirt: return "Dirt"
        }
    }

    /// Coefficient of rolling resistance (Crr)
    var crr: Double {
        switch self {
        case .pavedSmooth: return 0.0040
        case .pavedRough: return 0.0052
        case .gravel: return 0.0085
        case .dirt: return 0.0120
        }
    }

    /// FTMS Op Code 0x11 expects Crr in 0.0001 resolution (UInt8).
    var ftmsByte: UInt8 {
        UInt8(min(255, max(0, Int((crr * 10_000.0).rounded()))))
    }

    var iconName: String {
        switch self {
        case .pavedSmooth: return "road.lanes"
        case .pavedRough: return "road.lanes.curved.right"
        case .gravel: return "circle.grid.3x3.fill"
        case .dirt: return "leaf.fill"
        }
    }
}

enum RouteDifficulty: String, Codable, CaseIterable, Sendable {
    case easy
    case moderate
    case hard
    case epic

    var displayName: String {
        rawValue.capitalized
    }

    var color: Color {
        switch self {
        case .easy: return Color(red: 0.22, green: 0.85, blue: 0.48)
        case .moderate: return Color(red: 0.00, green: 0.83, blue: 1.00)
        case .hard: return Color(red: 1.00, green: 0.62, blue: 0.14)
        case .epic: return Color(red: 1.00, green: 0.27, blue: 0.34)
        }
    }
}

struct RoutePoint: Codable, Sendable, Equatable {
    let latitude: Double
    let longitude: Double
    let elevationMeters: Double
    let distanceMeters: Double
    let gradePercent: Double
    let headingDegrees: Double

    var coordinate: CLLocationCoordinate2D {
        CLLocationCoordinate2D(latitude: latitude, longitude: longitude)
    }
}

enum RouteRegionGroup: String, CaseIterable, Identifiable, Sendable {
    case all = "All"
    case sfMarin = "SF & Marin"
    case peninsula = "Peninsula"
    case southBay = "South Bay"
    case eastBay = "East Bay"
    case custom = "Custom"

    var id: String { rawValue }
}

struct TrailRoute: Identifiable, Codable, Sendable, Equatable {
    let id: String
    let name: String
    let region: String
    let subtitle: String
    let description: String
    let difficulty: RouteDifficulty
    let surfaceType: SurfaceType
    let elevationSource: String?
    let totalDistanceMeters: Double
    let totalElevationGainMeters: Double
    let totalElevationLossMeters: Double
    let maxGradePercent: Double
    let averageGradePercent: Double
    let isCustom: Bool
    let points: [RoutePoint]

    var elevationBadge: String {
        if let src = elevationSource {
            if src.contains("1m") { return "1m LiDAR" }
            if src.localizedCaseInsensitiveContains("lidar") { return "LiDAR" }
            if src.localizedCaseInsensitiveContains("gpx") { return "GPX" }
            return "DEM"
        }
        return isCustom ? "GPX" : "LiDAR"
    }

    var regionGroup: RouteRegionGroup {
        if isCustom { return .custom }
        let r = region.lowercased()
        if r.contains("south bay") || r.contains("palo alto") || r.contains("cupertino") || r.contains("san jose") || r.contains("saratoga") {
            return .southBay
        }
        if r.contains("east bay") || r.contains("berkeley") || r.contains("oakland") {
            return .eastBay
        }
        if r.contains("peninsula") || r.contains("woodside") || r.contains("crystal springs") || r.contains("coastside") {
            return .peninsula
        }
        return .sfMarin
    }

    var startCoordinate: CLLocationCoordinate2D {
        points.first?.coordinate ?? CLLocationCoordinate2D(latitude: 37.8270, longitude: -122.4997)
    }

    var minElevationMeters: Double {
        points.map(\.elevationMeters).min() ?? 0
    }

    var maxElevationMeters: Double {
        points.map(\.elevationMeters).max() ?? 0
    }

    var coordinates: [CLLocationCoordinate2D] {
        points.map(\.coordinate)
    }

    var boundingRegion: MKCoordinateRegion {
        guard !points.isEmpty else {
            return MKCoordinateRegion(
                center: CLLocationCoordinate2D(latitude: 37.78, longitude: -122.42),
                span: MKCoordinateSpan(latitudeDelta: 0.4, longitudeDelta: 0.4)
            )
        }
        var minLat = points[0].latitude
        var maxLat = points[0].latitude
        var minLon = points[0].longitude
        var maxLon = points[0].longitude
        for p in points {
            minLat = min(minLat, p.latitude)
            maxLat = max(maxLat, p.latitude)
            minLon = min(minLon, p.longitude)
            maxLon = max(maxLon, p.longitude)
        }
        let center = CLLocationCoordinate2D(
            latitude: (minLat + maxLat) / 2.0,
            longitude: (minLon + maxLon) / 2.0
        )
        let span = MKCoordinateSpan(
            latitudeDelta: max((maxLat - minLat) * 1.35, 0.015),
            longitudeDelta: max((maxLon - minLon) * 1.35, 0.015)
        )
        return MKCoordinateRegion(center: center, span: span)
    }

    static func gradeColor(for grade: Double) -> Color {
        switch grade {
        case ..<(-2.0):
            return Color(red: 0.25, green: 0.56, blue: 1.00)
        case -2.0..<2.0:
            return Color(red: 0.16, green: 0.85, blue: 0.62)
        case 2.0..<5.0:
            return Color(red: 0.96, green: 0.86, blue: 0.20)
        case 5.0..<8.0:
            return Color(red: 1.00, green: 0.55, blue: 0.14)
        case 8.0..<12.0:
            return Color(red: 0.98, green: 0.24, blue: 0.24)
        default:
            return Color(red: 0.72, green: 0.12, blue: 0.92)
        }
    }

    static func gradePlatformColor(for grade: Double) -> PlatformColor {
        PlatformColor(gradeColor(for: grade))
    }
}

struct RoutePosition: Sendable, Equatable {
    let coordinate: CLLocationCoordinate2D
    let elevationMeters: Double
    let gradePercent: Double
    let headingDegrees: Double
    let distanceMeters: Double
    let progressFraction: Double
    let remainingDistanceMeters: Double
    let upcomingMaxGradePercent: Double
    let upcomingSteepDistanceMeters: Double?
    let surfaceType: SurfaceType
    let pointIndex: Int

    static func == (lhs: RoutePosition, rhs: RoutePosition) -> Bool {
        lhs.coordinate.latitude == rhs.coordinate.latitude &&
        lhs.coordinate.longitude == rhs.coordinate.longitude &&
        lhs.elevationMeters == rhs.elevationMeters &&
        lhs.gradePercent == rhs.gradePercent &&
        lhs.headingDegrees == rhs.headingDegrees &&
        lhs.distanceMeters == rhs.distanceMeters &&
        lhs.progressFraction == rhs.progressFraction &&
        lhs.remainingDistanceMeters == rhs.remainingDistanceMeters &&
        lhs.upcomingMaxGradePercent == rhs.upcomingMaxGradePercent &&
        lhs.upcomingSteepDistanceMeters == rhs.upcomingSteepDistanceMeters &&
        lhs.surfaceType == rhs.surfaceType &&
        lhs.pointIndex == rhs.pointIndex
    }
}
