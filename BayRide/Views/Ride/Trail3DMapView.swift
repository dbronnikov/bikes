import SwiftUI
import MapKit
import QuartzCore
#if canImport(UIKit)
import UIKit
#endif
#if canImport(AppKit)
import AppKit
#endif

enum ChaseCameraPreset: String, CaseIterable, Identifiable {
    case street3D = "Road POV"
    case lowAero = "Low Aero"
    case chase3D = "3D Chase"
    case overview = "Overview"

    var id: String { rawValue }

    var pitch: CGFloat {
        switch self {
        case .street3D: return 70
        case .lowAero: return 74
        case .chase3D: return 65
        case .overview: return 25
        }
    }

    var distance: CLLocationDistance {
        switch self {
        case .street3D: return 150
        case .lowAero: return 195
        case .chase3D: return 340
        case .overview: return 2400
        }
    }

    var lookAheadMeters: Double {
        switch self {
        case .street3D: return 14.0
        case .lowAero: return 18.0
        case .chase3D: return 22.0
        case .overview: return 0.0
        }
    }

    var iconName: String {
        switch self {
        case .street3D: return "road.lanes"
        case .lowAero: return "scope"
        case .chase3D: return "video.fill"
        case .overview: return "map"
        }
    }

    var next: ChaseCameraPreset {
        let all = Self.allCases
        let idx = all.firstIndex(of: self) ?? 0
        return all[(idx + 1) % all.count]
    }
}

enum CockpitMapStyle: String, CaseIterable, Identifiable {
    case hybrid3D = "Hybrid"
    case satellite3D = "Satellite"
    case standard3D = "Standard"

    var id: String { rawValue }

    var configuration: MKMapConfiguration {
        switch self {
        case .hybrid3D:
            return MKHybridMapConfiguration(elevationStyle: .realistic)
        case .satellite3D:
            return MKImageryMapConfiguration(elevationStyle: .realistic)
        case .standard3D:
            return MKStandardMapConfiguration(elevationStyle: .realistic)
        }
    }

    var next: CockpitMapStyle {
        let all = Self.allCases
        let idx = all.firstIndex(of: self) ?? 0
        return all[(idx + 1) % all.count]
    }
}

@MainActor
struct Trail3DMapView {
    let route: TrailRoute
    let position: RoutePosition?
    let speedMPS: Double
    let isPaused: Bool
    let isActiveDisplay: Bool
    let isMiniMap: Bool
    let completedPoints: [RoutePoint]
    let cameraPreset: ChaseCameraPreset
    let mapStyle: CockpitMapStyle
    let ghostState: GhostLiveState?

    init(
        route: TrailRoute,
        position: RoutePosition?,
        speedMPS: Double = 0,
        isPaused: Bool = false,
        isActiveDisplay: Bool = true,
        isMiniMap: Bool = false,
        completedPoints: [RoutePoint],
        cameraPreset: ChaseCameraPreset,
        mapStyle: CockpitMapStyle,
        ghostState: GhostLiveState? = nil
    ) {
        self.route = route
        self.position = position
        self.speedMPS = speedMPS
        self.isPaused = isPaused
        self.isActiveDisplay = isActiveDisplay
        self.isMiniMap = isMiniMap
        self.completedPoints = completedPoints
        self.cameraPreset = cameraPreset
        self.mapStyle = mapStyle
        self.ghostState = ghostState
    }

    func makeCoordinator() -> Coordinator {
        Coordinator()
    }

    fileprivate func configureMapView(_ mapView: MKMapView, coordinator: Coordinator) {
        mapView.delegate = coordinator
        mapView.preferredConfiguration = isMiniMap
            ? MKStandardMapConfiguration(elevationStyle: .flat)
            : mapStyle.configuration
        mapView.showsCompass = false
        mapView.showsScale = false
        mapView.showsUserLocation = false
        mapView.isRotateEnabled = false
        mapView.isPitchEnabled = !isMiniMap
        mapView.isZoomEnabled = !isMiniMap
        mapView.isScrollEnabled = false
        #if os(iOS)
        mapView.isUserInteractionEnabled = !isMiniMap
        #endif
        mapView.pointOfInterestFilter = .excludingAll
        mapView.cameraZoomRange = MKMapView.CameraZoomRange(
            minCenterCoordinateDistance: 35,
            maxCenterCoordinateDistance: 5000
        )

        coordinator.attach(mapView: mapView, isMiniMap: isMiniMap)
        coordinator.installRoute(route, initialPreset: cameraPreset, on: mapView)
    }

    fileprivate func syncMapView(_ mapView: MKMapView, coordinator: Coordinator) {
        if coordinator.installedRouteId != route.id {
            coordinator.installRoute(route, initialPreset: cameraPreset, on: mapView)
        }
        if !isMiniMap && coordinator.currentMapStyle != mapStyle {
            coordinator.currentMapStyle = mapStyle
            mapView.preferredConfiguration = mapStyle.configuration
        }
        coordinator.setActive(isActiveDisplay: isActiveDisplay, isPaused: isPaused)
        coordinator.updateGhost(ghostState, on: mapView)
        if let pos = position {
            coordinator.updateTelemetry(
                route: route,
                position: pos,
                speedMPS: speedMPS,
                cameraPreset: cameraPreset,
                completedPoints: completedPoints,
                on: mapView
            )
        }
    }

    fileprivate static func dismantleMapView(_ mapView: MKMapView, coordinator: Coordinator) {
        coordinator.stopDisplayLink()
    }

    @MainActor
    final class Coordinator: NSObject, MKMapViewDelegate {
        var installedRouteId: String?
        var currentMapStyle: CockpitMapStyle = .hybrid3D

        private weak var mapView: MKMapView?
        private var isMiniMap: Bool = false
        private var displayLink: CADisplayLink?
        private var isActiveDisplay: Bool = true
        private var isPaused: Bool = false

        private var activeRoute: TrailRoute?
        private var anchorPosition: RoutePosition?
        private var anchorTimestamp: CFTimeInterval = CACurrentMediaTime()
        private var anchorSpeedMPS: Double = 0
        private var targetPreset: ChaseCameraPreset = .street3D
        private var lastPreset: ChaseCameraPreset?
        private var lastHeading: Double = 0
        private var lastFrameTimestamp: CFTimeInterval = CACurrentMediaTime()

        private var routePolyline: MKPolyline?
        private var completedPolyline: MKPolyline?
        private var routeGradientColors: [PlatformColor] = []
        private var routeGradientLocations: [CGFloat] = []
        private let riderAnnotation = RiderAnnotation()
        private let ghostAnnotation = GhostAnnotation()
        private var isGhostAdded = false
        private var lastRenderedCompletedCount: Int = 0
        private var lastRenderedCompletedDistance: Double = -1.0

        func attach(mapView: MKMapView, isMiniMap: Bool) {
            self.mapView = mapView
            self.isMiniMap = isMiniMap
            startDisplayLinkIfNeeded()
        }

        func setActive(isActiveDisplay: Bool, isPaused: Bool) {
            self.isActiveDisplay = isActiveDisplay
            self.isPaused = isPaused
            displayLink?.isPaused = !isActiveDisplay
        }

        func stopDisplayLink() {
            displayLink?.invalidate()
            displayLink = nil
        }

        private func startDisplayLinkIfNeeded() {
            guard displayLink == nil else { return }
            #if os(iOS)
            let link = CADisplayLink(target: self, selector: #selector(handleDisplayLink(_:)))
            #elseif os(macOS)
            guard let mapView else { return }
            let link = mapView.displayLink(target: self, selector: #selector(handleDisplayLink(_:)))
            #endif
            if isMiniMap {
                link.preferredFrameRateRange = CAFrameRateRange(minimum: 5, maximum: 15, preferred: 10)
            } else {
                link.preferredFrameRateRange = CAFrameRateRange(minimum: 30, maximum: 60, preferred: 60)
            }
            link.add(to: .main, forMode: .common)
            link.isPaused = !isActiveDisplay
            displayLink = link
        }

        func installRoute(_ route: TrailRoute, initialPreset: ChaseCameraPreset, on mapView: MKMapView) {
            if let old = routePolyline { mapView.removeOverlay(old) }
            if let oldComp = completedPolyline { mapView.removeOverlay(oldComp) }
            mapView.removeAnnotations(mapView.annotations)

            activeRoute = route
            installedRouteId = route.id
            lastRenderedCompletedCount = 0
            lastRenderedCompletedDistance = -1.0
            isGhostAdded = false
            targetPreset = initialPreset
            lastPreset = initialPreset

            let coords = route.coordinates
            guard coords.count >= 2 else { return }

            // Run-length compress gradient color stops by grade bucket for crisp colors & fast rendering
            // while keeping ALL full-resolution road-locked coordinates in MKPolyline.
            let total = max(1.0, route.totalDistanceMeters)
            var compressedColors: [PlatformColor] = []
            var compressedLocations: [CGFloat] = []
            var prevBucket: Int?
            for i in 0..<route.points.count {
                let pt = route.points[i]
                let loc = CGFloat(max(0.0, min(1.0, pt.distanceMeters / total)))
                let bucket = Self.gradeBucket(for: pt.gradePercent)
                let color = TrailRoute.gradePlatformColor(for: pt.gradePercent)
                if prevBucket == nil {
                    compressedColors.append(color)
                    compressedLocations.append(loc)
                    prevBucket = bucket
                } else if bucket != prevBucket {
                    let prevColor = compressedColors.last ?? color
                    let transitionLoc = max(compressedLocations.last ?? 0.0, loc - 0.0001)
                    if transitionLoc > (compressedLocations.last ?? -1.0) {
                        compressedColors.append(prevColor)
                        compressedLocations.append(transitionLoc)
                    }
                    compressedColors.append(color)
                    compressedLocations.append(loc)
                    prevBucket = bucket
                }
            }
            if let lastColor = route.points.last.map({ TrailRoute.gradePlatformColor(for: $0.gradePercent) }),
               let lastLoc = compressedLocations.last, lastLoc < 1.0 {
                compressedColors.append(lastColor)
                compressedLocations.append(1.0)
            }
            routeGradientColors = compressedColors
            routeGradientLocations = compressedLocations

            let poly = MKPolyline(coordinates: coords, count: coords.count)
            poly.title = "route"
            routePolyline = poly
            mapView.addOverlay(poly, level: .aboveRoads)

            let start = coords[0]
            riderAnnotation.coordinate = start
            riderAnnotation.headingDegrees = route.points.first?.headingDegrees ?? 0
            lastHeading = riderAnnotation.headingDegrees
            mapView.addAnnotation(riderAnnotation)

            let cam = makeCamera(
                coordinate: start,
                heading: lastHeading,
                gradePercent: route.points.first?.gradePercent ?? 0,
                speedMPS: 0,
                preset: initialPreset
            )
            mapView.setCamera(cam, animated: false)
        }

        func updateTelemetry(
            route: TrailRoute,
            position: RoutePosition,
            speedMPS: Double,
            cameraPreset: ChaseCameraPreset,
            completedPoints: [RoutePoint],
            on mapView: MKMapView
        ) {
            activeRoute = route
            anchorPosition = position
            anchorSpeedMPS = speedMPS
            anchorTimestamp = CACurrentMediaTime()

            let presetChanged = (lastPreset != cameraPreset)
            targetPreset = cameraPreset

            // Update road-locked completed-track overlay whenever vertex count changes or rider advances >= 4m
            let latestCompletedDist = completedPoints.last?.distanceMeters ?? 0.0
            if completedPoints.count >= 2 &&
               (completedPoints.count != lastRenderedCompletedCount ||
                abs(latestCompletedDist - lastRenderedCompletedDistance) >= 4.0) {
                lastRenderedCompletedCount = completedPoints.count
                lastRenderedCompletedDistance = latestCompletedDist
                let coords = completedPoints.map(\.coordinate)
                let newPoly = MKPolyline(coordinates: coords, count: coords.count)
                newPoly.title = "completed"
                let oldPoly = completedPolyline
                completedPolyline = newPoly
                mapView.addOverlay(newPoly, level: .aboveRoads)
                if let oldPoly {
                    mapView.removeOverlay(oldPoly)
                }
            }

            if presetChanged || isPaused || !isActiveDisplay {
                lastPreset = cameraPreset
                riderAnnotation.coordinate = position.coordinate
                riderAnnotation.headingDegrees = position.headingDegrees
                lastHeading = position.headingDegrees
                let cam = makeCamera(
                    coordinate: position.coordinate,
                    heading: lastHeading,
                    gradePercent: position.gradePercent,
                    speedMPS: speedMPS,
                    preset: cameraPreset
                )
                mapView.setCamera(cam, animated: presetChanged && !isMiniMap)
            }
        }

        @objc private func handleDisplayLink(_ link: CADisplayLink) {
            guard isActiveDisplay,
                  let mapView,
                  let route = activeRoute,
                  let anchor = anchorPosition else {
                return
            }

            let now = CACurrentMediaTime()
            let dt = max(0.001, min(0.1, now - lastFrameTimestamp))
            lastFrameTimestamp = now

            let elapsedSinceAnchor = max(0, min(0.25, now - anchorTimestamp))
            let extraDist = isPaused ? 0 : anchorSpeedMPS * elapsedSinceAnchor
            let smoothDist = min(route.totalDistanceMeters, anchor.distanceMeters + extraDist)
            let smoothPos = extraDist > 0.05
                ? RouteEngine.position(on: route, atDistance: smoothDist)
                : anchor

            riderAnnotation.coordinate = smoothPos.coordinate
            riderAnnotation.headingDegrees = smoothPos.headingDegrees

            // Smooth heading exponential filter for buttery switchback tracking
            let headingBlend = 1.0 - exp(-dt * (isMiniMap ? 5.0 : 6.5))
            let smoothHeading = RouteEngine.interpolateHeading(
                from: lastHeading,
                to: smoothPos.headingDegrees,
                fraction: headingBlend
            )
            lastHeading = smoothHeading

            let cam = makeCamera(
                coordinate: smoothPos.coordinate,
                heading: smoothHeading,
                gradePercent: smoothPos.gradePercent,
                speedMPS: anchorSpeedMPS,
                preset: targetPreset
            )
            mapView.setCamera(cam, animated: false)
        }

        private static func gradeBucket(for grade: Double) -> Int {
            switch grade {
            case ..<(-2.0): return 0
            case -2.0..<2.0: return 1
            case 2.0..<5.0: return 2
            case 5.0..<8.0: return 3
            case 8.0..<12.0: return 4
            default: return 5
            }
        }

        private func makeCamera(
            coordinate: CLLocationCoordinate2D,
            heading: Double,
            gradePercent: Double,
            speedMPS: Double,
            preset: ChaseCameraPreset
        ) -> MKMapCamera {
            if isMiniMap {
                let target = offsetCoordinate(from: coordinate, distanceMeters: 48.0, bearingDegrees: heading)
                return MKMapCamera(
                    lookingAtCenter: target,
                    fromDistance: 440,
                    pitch: 28,
                    heading: heading
                )
            }

            let effectiveDistance: CLLocationDistance
            let effectivePitch: CGFloat
            let effectiveLookAhead: Double
            if preset == .street3D {
                // Road POV: clears 3D Flyover tree canopies (~50m eye altitude) while keeping rider puck & grade ribbon framed
                let speedStretch = WorldMath.clamp((speedMPS - 4.0) * 1.8, min: 0.0, max: 22.0)
                effectiveDistance = 144.0 + speedStretch
                let gradePitchAdj = WorldMath.clamp(-gradePercent * 0.16, min: -2.0, max: 2.0)
                effectivePitch = CGFloat(WorldMath.clamp(70.0 + gradePitchAdj, min: 68.0, max: 72.0))
                // Compensate for elevated uphill terrain shifting upward in MapKit's pitched projection
                effectiveLookAhead = 24.0 + WorldMath.clamp(gradePercent * 2.4, min: -4.0, max: 28.0)
            } else {
                effectiveDistance = preset.distance
                effectivePitch = preset.pitch
                effectiveLookAhead = preset.lookAheadMeters
            }

            let targetCoord = offsetCoordinate(
                from: coordinate,
                distanceMeters: effectiveLookAhead,
                bearingDegrees: heading
            )
            return MKMapCamera(
                lookingAtCenter: targetCoord,
                fromDistance: effectiveDistance,
                pitch: effectivePitch,
                heading: heading
            )
        }

        private func offsetCoordinate(
            from coord: CLLocationCoordinate2D,
            distanceMeters: Double,
            bearingDegrees: Double
        ) -> CLLocationCoordinate2D {
            guard distanceMeters > 0.1 else { return coord }
            let angular = distanceMeters / 6_371_000.0
            let bearing = bearingDegrees * .pi / 180.0
            let lat1 = coord.latitude * .pi / 180.0
            let lon1 = coord.longitude * .pi / 180.0
            let lat2 = asin(sin(lat1) * cos(angular) + cos(lat1) * sin(angular) * cos(bearing))
            let lon2 = lon1 + atan2(
                sin(bearing) * sin(angular) * cos(lat1),
                cos(angular) - sin(lat1) * sin(lat2)
            )
            return CLLocationCoordinate2D(latitude: lat2 * 180.0 / .pi, longitude: lon2 * 180.0 / .pi)
        }

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            guard let polyline = overlay as? MKPolyline else {
                return MKOverlayRenderer(overlay: overlay)
            }
            if polyline.title == "completed" {
                let renderer = MKPolylineRenderer(polyline: polyline)
                renderer.strokeColor = PlatformColor(red: 0.0, green: 0.88, blue: 1.0, alpha: 0.95)
                renderer.lineWidth = isMiniMap ? 5.0 : 7.5
                renderer.lineCap = .round
                renderer.lineJoin = .round
                return renderer
            } else {
                let renderer = MKGradientPolylineRenderer(polyline: polyline)
                if routeGradientColors.count >= 2 && routeGradientColors.count == routeGradientLocations.count {
                    renderer.setColors(routeGradientColors, locations: routeGradientLocations)
                } else {
                    renderer.setColors([PlatformColor.systemCyan, PlatformColor.systemOrange], locations: [0, 1])
                }
                renderer.lineWidth = isMiniMap ? 4.5 : 6.0
                renderer.lineCap = .round
                renderer.lineJoin = .round
                return renderer
            }
        }

        func updateGhost(_ ghostState: GhostLiveState?, on mapView: MKMapView) {
            if let ghostState {
                ghostAnnotation.coordinate = ghostState.ghostCoordinate
                ghostAnnotation.headingDegrees = ghostState.ghostHeadingDegrees
                ghostAnnotation.isAhead = ghostState.isAhead
                if !isGhostAdded {
                    mapView.addAnnotation(ghostAnnotation)
                    isGhostAdded = true
                }
            } else if isGhostAdded {
                mapView.removeAnnotation(ghostAnnotation)
                isGhostAdded = false
            }
        }

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            if let ghost = annotation as? GhostAnnotation {
                let id = isMiniMap ? "MiniGhostPuck" : "GhostPuck"
                let view = (mapView.dequeueReusableAnnotationView(withIdentifier: id) as? GhostPuckAnnotationView)
                    ?? GhostPuckAnnotationView(annotation: ghost, reuseIdentifier: id, compact: isMiniMap)
                view.annotation = ghost
                return view
            }
            guard let rider = annotation as? RiderAnnotation else { return nil }
            let id = isMiniMap ? "MiniRiderPuck" : "RiderPuck"
            let view = (mapView.dequeueReusableAnnotationView(withIdentifier: id) as? RiderPuckAnnotationView)
                ?? RiderPuckAnnotationView(annotation: rider, reuseIdentifier: id, compact: isMiniMap)
            view.annotation = rider
            view.updateHeading(rider.headingDegrees)
            return view
        }
    }
}

#if os(iOS)
extension Trail3DMapView: UIViewRepresentable {
    func makeUIView(context: Context) -> MKMapView {
        let mapView = MKMapView()
        configureMapView(mapView, coordinator: context.coordinator)
        return mapView
    }

    func updateUIView(_ mapView: MKMapView, context: Context) {
        syncMapView(mapView, coordinator: context.coordinator)
    }

    static func dismantleUIView(_ uiView: MKMapView, coordinator: Coordinator) {
        dismantleMapView(uiView, coordinator: coordinator)
    }
}
#elseif os(macOS)
extension Trail3DMapView: NSViewRepresentable {
    func makeNSView(context: Context) -> MKMapView {
        let mapView = MKMapView()
        configureMapView(mapView, coordinator: context.coordinator)
        return mapView
    }

    func updateNSView(_ mapView: MKMapView, context: Context) {
        syncMapView(mapView, coordinator: context.coordinator)
    }

    static func dismantleNSView(_ nsView: MKMapView, coordinator: Coordinator) {
        dismantleMapView(nsView, coordinator: coordinator)
    }
}
#endif

/// Compact heading & live grade chip overlaid on cockpit PiP cards.
struct CompassGradeChip: View {
    let headingDegrees: Double
    let gradePercent: Double

    private var cardinalDirection: String {
        let dirs = ["N", "NE", "E", "SE", "S", "SW", "W", "NW"]
        let normalized = ((headingDegrees.truncatingRemainder(dividingBy: 360)) + 360).truncatingRemainder(dividingBy: 360)
        let idx = Int(((normalized + 22.5) / 45.0).rounded(.down)) % 8
        return dirs[idx]
    }

    var body: some View {
        let gradeColor = TrailRoute.gradeColor(for: gradePercent)
        HStack(spacing: 4) {
            Image(systemName: "location.north.fill")
                .font(.system(size: 8, weight: .bold))
                .foregroundStyle(.cyan)
                .rotationEffect(.degrees(headingDegrees))
            Text(cardinalDirection)
                .font(.system(size: 8, weight: .black))
                .foregroundStyle(.white.opacity(0.92))
            Text(String(format: "%+.1f%%", gradePercent))
                .font(.system(size: 8, weight: .black).monospacedDigit())
                .foregroundStyle(gradeColor)
        }
        .padding(.horizontal, 6)
        .padding(.vertical, 3)
        .background(Color.black.opacity(0.76), in: Capsule())
        .overlay(Capsule().stroke(Color.white.opacity(0.16), lineWidth: 0.7))
    }
}

/// Compact heading-up Mini-Map PiP view shown over Street-First navigation.
/// Tapping the mini-map swaps between Street-First and 3D Map-First modes.
struct TrailMiniMapPiPView: View {
    let route: TrailRoute
    let position: RoutePosition?
    let speedMPS: Double
    let isPaused: Bool
    let completedPoints: [RoutePoint]
    let ghostState: GhostLiveState?
    let onSwapToMap: () -> Void
    let onClose: () -> Void

    init(
        route: TrailRoute,
        position: RoutePosition?,
        speedMPS: Double,
        isPaused: Bool,
        completedPoints: [RoutePoint],
        ghostState: GhostLiveState? = nil,
        onSwapToMap: @escaping () -> Void,
        onClose: @escaping () -> Void
    ) {
        self.route = route
        self.position = position
        self.speedMPS = speedMPS
        self.isPaused = isPaused
        self.completedPoints = completedPoints
        self.ghostState = ghostState
        self.onSwapToMap = onSwapToMap
        self.onClose = onClose
    }

    @State private var isExpanded: Bool = false

    private var cardWidth: CGFloat { isExpanded ? 290 : 188 }
    private var cardHeight: CGFloat { isExpanded ? 195 : 132 }

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 6) {
                Image(systemName: "map.fill")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundStyle(.cyan)
                Text("MINI-MAP")
                    .font(.system(size: 9, weight: .heavy))
                    .foregroundStyle(.white.opacity(0.92))
                    .tracking(0.6)
                Spacer()
                Button(action: onSwapToMap) {
                    Text("Swap")
                        .font(.system(size: 8, weight: .black))
                        .foregroundStyle(.black)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.cyan, in: Capsule())
                }
                .buttonStyle(.plain)
                .help("Swap to fullscreen 3D Map (⌘M)")
                Button {
                    withAnimation(.spring(duration: 0.25)) {
                        isExpanded.toggle()
                    }
                } label: {
                    Image(systemName: isExpanded ? "arrow.down.right.and.arrow.up.left" : "plus.magnifyingglass")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(.white.opacity(0.8))
                }
                .buttonStyle(.plain)
                .help(isExpanded ? "Shrink Mini-Map" : "Expand Mini-Map")
                Button(action: onClose) {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 12))
                        .foregroundStyle(.white.opacity(0.7))
                }
                .buttonStyle(.plain)
                .help("Hide Mini-Map PiP (⌥⌘P)")
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 6)
            .background(Color.black.opacity(0.84))

            Trail3DMapView(
                route: route,
                position: position,
                speedMPS: speedMPS,
                isPaused: isPaused,
                isActiveDisplay: true,
                isMiniMap: true,
                completedPoints: completedPoints,
                cameraPreset: .overview,
                mapStyle: .standard3D,
                ghostState: ghostState
            )
            .frame(width: cardWidth, height: cardHeight)
            .allowsHitTesting(false)
            .overlay(alignment: .bottomLeading) {
                if let position {
                    CompassGradeChip(
                        headingDegrees: position.headingDegrees,
                        gradePercent: position.gradePercent
                    )
                    .padding(6)
                }
            }
            .contentShape(Rectangle())
            .onTapGesture(perform: onSwapToMap)
        }
        .frame(width: cardWidth)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(Color.cyan.opacity(0.45), lineWidth: 1.2)
        )
        .shadow(color: .black.opacity(0.55), radius: 14, y: 6)
    }
}

final class RiderAnnotation: NSObject, MKAnnotation {
    @objc dynamic var coordinate: CLLocationCoordinate2D = CLLocationCoordinate2D(latitude: 37.8270, longitude: -122.4997)
    var headingDegrees: Double = 0
}

final class GhostAnnotation: NSObject, MKAnnotation {
    @objc dynamic var coordinate: CLLocationCoordinate2D = CLLocationCoordinate2D(latitude: 37.8270, longitude: -122.4997)
    var headingDegrees: Double = 0
    var isAhead: Bool = false
}

final class GhostPuckAnnotationView: MKAnnotationView {
    private let haloLayer = CAShapeLayer()
    private let dotLayer = CAShapeLayer()

    #if os(macOS)
    override var isFlipped: Bool { true }
    #endif

    init(annotation: MKAnnotation?, reuseIdentifier: String?, compact: Bool = false) {
        super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
        let size: CGFloat = compact ? 24 : 36
        frame = CGRect(x: 0, y: 0, width: size, height: size)
        canShowCallout = false
        zPriority = .defaultSelected

        #if os(macOS)
        wantsLayer = true
        layer?.isGeometryFlipped = true
        let targetLayer: CALayer? = self.layer
        #else
        backgroundColor = .clear
        let targetLayer: CALayer? = self.layer
        #endif

        let scale = size / 36.0
        let purple = PlatformColor(red: 0.78, green: 0.36, blue: 1.0, alpha: 1.0)
        let amber = PlatformColor(red: 1.0, green: 0.65, blue: 0.18, alpha: 1.0)

        let haloPath = CGPath(ellipseIn: CGRect(x: 2 * scale, y: 2 * scale, width: 32 * scale, height: 32 * scale), transform: nil)
        haloLayer.path = haloPath
        haloLayer.fillColor = purple.withAlphaComponent(0.28).cgColor
        haloLayer.strokeColor = amber.withAlphaComponent(0.85).cgColor
        haloLayer.lineWidth = compact ? 1.2 : 1.8
        targetLayer?.addSublayer(haloLayer)

        let dotPath = CGPath(ellipseIn: CGRect(x: 9 * scale, y: 9 * scale, width: 18 * scale, height: 18 * scale), transform: nil)
        dotLayer.path = dotPath
        dotLayer.fillColor = purple.cgColor
        dotLayer.strokeColor = PlatformColor.white.cgColor
        dotLayer.lineWidth = compact ? 1.8 : 2.5
        dotLayer.shadowColor = purple.cgColor
        dotLayer.shadowRadius = compact ? 5 : 9
        dotLayer.shadowOpacity = 0.9
        dotLayer.shadowOffset = .zero
        targetLayer?.addSublayer(dotLayer)
    }

    required init?(coder aDecoder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }
}

final class RiderPuckAnnotationView: MKAnnotationView {
    private let haloLayer = CAShapeLayer()
    private let dotLayer = CAShapeLayer()
    private let arrowLayer = CAShapeLayer()

    #if os(macOS)
    override var isFlipped: Bool { true }
    #endif

    init(annotation: MKAnnotation?, reuseIdentifier: String?, compact: Bool = false) {
        super.init(annotation: annotation, reuseIdentifier: reuseIdentifier)
        let size: CGFloat = compact ? 30 : 44
        frame = CGRect(x: 0, y: 0, width: size, height: size)
        canShowCallout = false
        zPriority = .max

        #if os(macOS)
        wantsLayer = true
        layer?.isGeometryFlipped = true
        let targetLayer: CALayer? = self.layer
        #else
        backgroundColor = .clear
        let targetLayer: CALayer? = self.layer
        #endif

        let scale = size / 44.0
        let haloPath = CGPath(ellipseIn: CGRect(x: 4 * scale, y: 4 * scale, width: 36 * scale, height: 36 * scale), transform: nil)
        haloLayer.path = haloPath
        haloLayer.fillColor = PlatformColor(red: 0.0, green: 0.85, blue: 1.0, alpha: 0.28).cgColor
        haloLayer.strokeColor = PlatformColor(red: 0.0, green: 0.90, blue: 1.0, alpha: 0.85).cgColor
        haloLayer.lineWidth = 1.5
        targetLayer?.addSublayer(haloLayer)

        let dotPath = CGPath(ellipseIn: CGRect(x: 11 * scale, y: 11 * scale, width: 22 * scale, height: 22 * scale), transform: nil)
        dotLayer.path = dotPath
        dotLayer.fillColor = PlatformColor(red: 0.0, green: 0.83, blue: 1.0, alpha: 1.0).cgColor
        dotLayer.strokeColor = PlatformColor.white.cgColor
        dotLayer.lineWidth = compact ? 2.2 : 3.0
        dotLayer.shadowColor = PlatformColor.cyan.cgColor
        dotLayer.shadowRadius = compact ? 5 : 8
        dotLayer.shadowOpacity = 0.85
        dotLayer.shadowOffset = .zero
        targetLayer?.addSublayer(dotLayer)

        let arrow = CGMutablePath()
        arrow.move(to: CGPoint(x: 22 * scale, y: 0))
        arrow.addLine(to: CGPoint(x: 27 * scale, y: 10 * scale))
        arrow.addLine(to: CGPoint(x: 17 * scale, y: 10 * scale))
        arrow.closeSubpath()
        arrowLayer.path = arrow
        arrowLayer.fillColor = PlatformColor.white.cgColor
        targetLayer?.addSublayer(arrowLayer)
    }

    required init?(coder aDecoder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func updateHeading(_ headingDegrees: Double) {
        // Because MKMapCamera rotates the map to match rider heading, the puck points "up" relative to camera
        #if os(iOS)
        transform = .identity
        #else
        layer?.setAffineTransform(.identity)
        #endif
    }
}
