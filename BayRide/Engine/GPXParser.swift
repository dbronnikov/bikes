import Foundation

enum GPXParserError: LocalizedError {
    case invalidXML
    case tooFewTrackPoints

    var errorDescription: String? {
        switch self {
        case .invalidXML: return "Could not parse the selected GPX file."
        case .tooFewTrackPoints: return "The GPX file must contain at least 2 track points."
        }
    }
}

final class GPXParser: NSObject, XMLParserDelegate {
    private struct RawPoint {
        let latitude: Double
        let longitude: Double
        var elevationMeters: Double
    }

    private var trackName: String?
    private var currentElement: String = ""
    private var currentText: String = ""
    private var currentLat: Double?
    private var currentLon: Double?
    private var currentEle: Double?
    private var inTrackPoint: Bool = false
    private var rawPoints: [RawPoint] = []

    static func parse(
        data: Data,
        fallbackName: String = "Custom GPX Route",
        surfaceType: SurfaceType = .pavedSmooth
    ) throws -> TrailRoute {
        let handler = GPXParser()
        let parser = XMLParser(data: data)
        parser.delegate = handler
        guard parser.parse() else {
            throw GPXParserError.invalidXML
        }
        return try handler.buildRoute(fallbackName: fallbackName, surfaceType: surfaceType)
    }

    static func parse(
        url: URL,
        surfaceType: SurfaceType = .pavedSmooth
    ) throws -> TrailRoute {
        let data = try Data(contentsOf: url)
        let fallback = url.deletingPathExtension().lastPathComponent
            .replacingOccurrences(of: "_", with: " ")
            .replacingOccurrences(of: "-", with: " ")
        return try parse(data: data, fallbackName: fallback, surfaceType: surfaceType)
    }

    // MARK: - XMLParserDelegate

    func parser(
        _ parser: XMLParser,
        didStartElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?,
        attributes attributeDict: [String: String] = [:]
    ) {
        currentElement = elementName.lowercased()
        currentText = ""

        if currentElement == "trkpt" || currentElement == "rtept" {
            inTrackPoint = true
            currentLat = attributeDict["lat"].flatMap(Double.init)
            currentLon = attributeDict["lon"].flatMap(Double.init)
            currentEle = nil
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        currentText += string
    }

    func parser(
        _ parser: XMLParser,
        didEndElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?
    ) {
        let tag = elementName.lowercased()
        let trimmed = currentText.trimmingCharacters(in: .whitespacesAndNewlines)

        if tag == "name" && !inTrackPoint && trackName == nil && !trimmed.isEmpty {
            trackName = trimmed
        } else if tag == "ele" && inTrackPoint {
            currentEle = Double(trimmed)
        } else if tag == "trkpt" || tag == "rtept" {
            if let lat = currentLat, let lon = currentLon {
                rawPoints.append(
                    RawPoint(
                        latitude: lat,
                        longitude: lon,
                        elevationMeters: currentEle ?? 0.0
                    )
                )
            }
            inTrackPoint = false
            currentLat = nil
            currentLon = nil
            currentEle = nil
        }
        currentText = ""
    }

    // MARK: - Route Assembly

    private func buildRoute(fallbackName: String, surfaceType: SurfaceType) throws -> TrailRoute {
        guard rawPoints.count >= 2 else {
            throw GPXParserError.tooFewTrackPoints
        }

        // Deduplicate identical consecutive points
        var filtered: [RawPoint] = [rawPoints[0]]
        for i in 1..<rawPoints.count {
            let prev = filtered[filtered.count - 1]
            let curr = rawPoints[i]
            let d = RouteEngine.haversineMeters(
                lat1: prev.latitude, lon1: prev.longitude,
                lat2: curr.latitude, lon2: curr.longitude
            )
            if d >= 1.0 {
                filtered.append(curr)
            }
        }
        guard filtered.count >= 2 else {
            throw GPXParserError.tooFewTrackPoints
        }

        var distances: [Double] = [0.0]
        for i in 1..<filtered.count {
            let d = RouteEngine.haversineMeters(
                lat1: filtered[i - 1].latitude, lon1: filtered[i - 1].longitude,
                lat2: filtered[i].latitude, lon2: filtered[i].longitude
            )
            distances.append(distances[distances.count - 1] + d)
        }

        let rawElevations = filtered.map(\.elevationMeters)
        let smoothedElevs = RouteEngine.gaussianSmooth(
            distances: distances,
            values: rawElevations,
            sigmaMeters: 40.0
        )

        var points: [RoutePoint] = []
        points.reserveCapacity(filtered.count)
        var totalGain = 0.0
        var totalLoss = 0.0
        var maxGrade = -100.0

        for i in 0..<filtered.count {
            let p = filtered[i]
            let elev = smoothedElevs[i]
            let dist = distances[i]

            if i > 0 {
                let de = smoothedElevs[i] - smoothedElevs[i - 1]
                if de > 0 { totalGain += de } else { totalLoss += abs(de) }
            }

            let ds: Double
            let de: Double
            if i == 0 {
                ds = distances[1] - distances[0]
                de = smoothedElevs[1] - smoothedElevs[0]
            } else if i == filtered.count - 1 {
                ds = distances[i] - distances[i - 1]
                de = smoothedElevs[i] - smoothedElevs[i - 1]
            } else {
                ds = distances[i + 1] - distances[i - 1]
                de = smoothedElevs[i + 1] - smoothedElevs[i - 1]
            }
            let rawGrade = ds > 0.5 ? (de / ds) * 100.0 : 0.0
            let grade = max(-15.0, min(20.0, rawGrade))
            maxGrade = max(maxGrade, grade)

            let heading: Double
            if i < filtered.count - 1 {
                heading = RouteEngine.bearingDegrees(
                    lat1: p.latitude, lon1: p.longitude,
                    lat2: filtered[i + 1].latitude, lon2: filtered[i + 1].longitude
                )
            } else {
                heading = RouteEngine.bearingDegrees(
                    lat1: filtered[i - 1].latitude, lon1: filtered[i - 1].longitude,
                    lat2: p.latitude, lon2: p.longitude
                )
            }

            points.append(
                RoutePoint(
                    latitude: p.latitude,
                    longitude: p.longitude,
                    elevationMeters: elev,
                    distanceMeters: dist,
                    gradePercent: grade,
                    headingDegrees: heading
                )
            )
        }

        let totalDist = distances[distances.count - 1]
        let netElev = smoothedElevs[smoothedElevs.count - 1] - smoothedElevs[0]
        let avgGrade = totalDist > 0 ? (netElev / totalDist) * 100.0 : 0.0

        let difficulty: RouteDifficulty
        if totalGain >= 700 || totalDist >= 30_000 {
            difficulty = .epic
        } else if totalGain >= 350 || maxGrade >= 10.0 {
            difficulty = .hard
        } else if totalGain >= 150 || totalDist >= 12_000 {
            difficulty = .moderate
        } else {
            difficulty = .easy
        }

        let cleanName = (trackName?.isEmpty == false ? trackName! : fallbackName)
        let slug = "gpx_" + UUID().uuidString.prefix(8).lowercased()

        return TrailRoute(
            id: slug,
            name: cleanName,
            region: "Imported GPX",
            subtitle: String(format: "%.1f km • %.0f m gain", totalDist / 1000.0, totalGain),
            description: "Custom route imported from a GPX file.",
            difficulty: difficulty,
            surfaceType: surfaceType,
            elevationSource: "GPX Track",
            totalDistanceMeters: totalDist,
            totalElevationGainMeters: totalGain,
            totalElevationLossMeters: totalLoss,
            maxGradePercent: maxGrade == -100.0 ? 0.0 : maxGrade,
            averageGradePercent: avgGrade,
            isCustom: true,
            points: points
        )
    }
}
