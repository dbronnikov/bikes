import Foundation

enum GhostCodecError: LocalizedError, Equatable {
    case exportNotAllowedForSource(GhostSource)
    case invalidFormat(String)
    case unsupportedVersion(String)
    case tooFewSamples
    case missingTimestamps
    case invalidXML
    case invalidFIT(String)

    var errorDescription: String? {
        switch self {
        case .exportNotAllowedForSource(let source):
            return "Only locally recorded BayRide rides can be exported as .bayride-ghost files (cannot export \(source.displayName))."
        case .invalidFormat(let msg):
            return "Invalid ghost file format: \(msg)"
        case .unsupportedVersion(let ver):
            return "Unsupported ghost file version: \(ver)"
        case .tooFewSamples:
            return "The ghost file must contain at least 2 valid samples."
        case .missingTimestamps:
            return "This file does not contain timing information required to build a ghost."
        case .invalidXML:
            return "Could not parse the GPX ghost file."
        case .invalidFIT(let msg):
            return "Could not parse the FIT ghost file: \(msg)"
        }
    }
}

enum GhostFileCodec {
    static let fileExtension = "bayride-ghost"

    /// Encodes a `GhostTrack` into the `bayride-ghost-v1` JSON format.
    /// STRICT COMPLIANCE: Refuses to export any ghost whose `source != .localHistory`
    /// so Strava API data is never exported for sharing.
    static func encode(_ ghost: GhostTrack) throws -> Data {
        guard ghost.source == .localHistory else {
            throw GhostCodecError.exportNotAllowedForSource(ghost.source)
        }
        guard ghost.samples.count >= 2 else {
            throw GhostCodecError.tooFewSamples
        }

        let payload = BayRideGhostFile(
            format: BayRideGhostFile.currentFormat,
            id: ghost.id,
            name: ghost.name,
            source: ghost.source,
            routeId: ghost.routeId,
            routeName: ghost.routeName,
            segmentId: ghost.segmentId,
            segmentName: ghost.segmentName,
            createdAt: ghost.createdAt,
            totalDistanceMeters: ghost.totalDistanceMeters,
            totalElapsedSeconds: ghost.totalElapsedSeconds,
            averagePowerWatts: ghost.averagePowerWatts,
            samples: ghost.samples
        )
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        return try encoder.encode(payload)
    }

    /// Writes an exportable `.bayride-ghost` file to a temporary URL ready for `ShareSheet`.
    static func writeTemporaryExport(_ ghost: GhostTrack) throws -> URL {
        let data = try encode(ghost)
        let sanitized = ghost.name
            .lowercased()
            .replacingOccurrences(of: "[^a-z0-9]+", with: "_", options: .regularExpression)
            .trimmingCharacters(in: CharacterSet(charactersIn: "_"))
        let baseName = sanitized.isEmpty ? "bayride_ghost" : sanitized
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("\(baseName).\(fileExtension)")
        try data.write(to: url, options: .atomic)
        return url
    }

    /// Decodes a `bayride-ghost-v1` JSON payload into an imported `GhostTrack`.
    static func decode(data: Data) throws -> GhostTrack {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        let file: BayRideGhostFile
        do {
            file = try decoder.decode(BayRideGhostFile.self, from: data)
        } catch {
            throw GhostCodecError.invalidFormat(error.localizedDescription)
        }
        guard file.format == BayRideGhostFile.currentFormat else {
            throw GhostCodecError.unsupportedVersion(file.format)
        }
        guard file.samples.count >= 2 else {
            throw GhostCodecError.tooFewSamples
        }
        return GhostTrack(
            id: file.id,
            name: file.name,
            source: .importedFile,
            routeId: file.routeId,
            routeName: file.routeName,
            segmentId: file.segmentId,
            segmentName: file.segmentName,
            createdAt: file.createdAt,
            totalDistanceMeters: file.totalDistanceMeters,
            totalElapsedSeconds: file.totalElapsedSeconds,
            averagePowerWatts: file.averagePowerWatts,
            samples: file.samples,
            startOffsetMeters: 0.0
        )
    }

    /// Dispatches ghost import based on file extension (`.bayride-ghost`, `.json`, `.gpx`, `.fit`).
    static func importGhost(
        data: Data,
        fileExtension: String,
        fallbackName: String = "Imported Ghost"
    ) throws -> GhostTrack {
        switch fileExtension.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: ".")) {
        case "bayride-ghost", "json":
            return try decode(data: data)
        case "gpx":
            return try decodeTimedGPX(data: data, fallbackName: fallbackName)
        case "fit":
            return try decodeTimedFIT(data: data, fallbackName: fallbackName)
        default:
            // Attempt JSON decode first, then GPX fallback
            if let track = try? decode(data: data) {
                return track
            }
            throw GhostCodecError.invalidFormat("Unsupported extension '.\(fileExtension)'.")
        }
    }

    static func importGhost(url: URL) throws -> GhostTrack {
        let data = try Data(contentsOf: url)
        let ext = url.pathExtension.isEmpty ? "bayride-ghost" : url.pathExtension
        let fallback = url.deletingPathExtension().lastPathComponent
            .replacingOccurrences(of: "_", with: " ")
            .replacingOccurrences(of: "-", with: " ")
        return try importGhost(data: data, fileExtension: ext, fallbackName: fallback)
    }

    // MARK: - Timed GPX Decoder

    static func decodeTimedGPX(data: Data, fallbackName: String = "Imported GPX Ghost") throws -> GhostTrack {
        let delegate = TimedGPXDelegate()
        let parser = XMLParser(data: data)
        parser.delegate = delegate
        guard parser.parse() else {
            throw GhostCodecError.invalidXML
        }
        let raw = delegate.points
        guard raw.count >= 2 else {
            throw GhostCodecError.tooFewSamples
        }
        guard raw.allSatisfy({ $0.time != nil }) || raw.compactMap(\.time).count >= 2 else {
            throw GhostCodecError.missingTimestamps
        }

        let timed = raw.compactMap { pt -> (lat: Double, lon: Double, ele: Double, time: Date, power: Int?)? in
            guard let t = pt.time else { return nil }
            return (pt.latitude, pt.longitude, pt.elevation, t, pt.powerWatts)
        }
        guard timed.count >= 2, let startTime = timed.first?.time else {
            throw GhostCodecError.missingTimestamps
        }

        var samples: [GhostSample] = []
        samples.reserveCapacity(timed.count)
        var cumulativeDist = 0.0
        var powerSum = 0
        var powerCount = 0

        for i in 0..<timed.count {
            let curr = timed[i]
            let elapsed = max(0.0, curr.time.timeIntervalSince(startTime))
            var speed = 0.0
            if i > 0 {
                let prev = timed[i - 1]
                let dd = RouteEngine.haversineMeters(
                    lat1: prev.lat, lon1: prev.lon,
                    lat2: curr.lat, lon2: curr.lon
                )
                cumulativeDist += dd
                let dt = curr.time.timeIntervalSince(prev.time)
                speed = dt > 0.05 ? dd / dt : 0.0
            }
            if let p = curr.power, p >= 0 {
                powerSum += p
                powerCount += 1
            }
            samples.append(GhostSample(
                distanceMeters: cumulativeDist,
                elapsedSeconds: elapsed,
                powerWatts: curr.power,
                speedMPS: speed,
                elevationMeters: curr.ele
            ))
        }

        guard let last = samples.last, last.elapsedSeconds > 0 else {
            throw GhostCodecError.missingTimestamps
        }
        let name = delegate.trackName?.isEmpty == false ? delegate.trackName! : fallbackName
        let avgWatts = powerCount > 0 ? Int((Double(powerSum) / Double(powerCount)).rounded()) : nil

        return GhostTrack(
            id: "gpx-ghost-\(UUID().uuidString.prefix(8).lowercased())",
            name: name,
            source: .importedFile,
            routeId: nil,
            routeName: nil,
            segmentId: nil,
            segmentName: nil,
            createdAt: startTime,
            totalDistanceMeters: cumulativeDist,
            totalElapsedSeconds: last.elapsedSeconds,
            averagePowerWatts: avgWatts,
            samples: samples,
            startOffsetMeters: 0.0
        )
    }

    // MARK: - Timed FIT Decoder

    static func decodeTimedFIT(data: Data, fallbackName: String = "Imported FIT Ghost") throws -> GhostTrack {
        let bytes = [UInt8](data)
        guard bytes.count >= 14 else {
            throw GhostCodecError.invalidFIT("File is too short.")
        }
        let headerSize = Int(bytes[0])
        guard headerSize == 12 || headerSize == 14, headerSize + 2 <= bytes.count else {
            throw GhostCodecError.invalidFIT("Invalid FIT header size.")
        }
        guard bytes[8..<12].elementsEqual(Array(".FIT".utf8)) else {
            throw GhostCodecError.invalidFIT("Missing .FIT signature.")
        }
        let dataSize = Int(readUInt32(bytes, offset: 4, bigEndian: false))
        let payloadEnd = headerSize + dataSize
        guard dataSize >= 0, payloadEnd + 2 <= bytes.count else {
            throw GhostCodecError.invalidFIT("Truncated FIT payload.")
        }
        let expectedCRC = FITFileEncoder.crc16(bytes[0..<payloadEnd])
        let actualCRC = readUInt16(bytes, offset: payloadEnd, bigEndian: false)
        guard actualCRC == expectedCRC else {
            throw GhostCodecError.invalidFIT("CRC mismatch.")
        }

        struct FieldSpec { let num: UInt8; let size: Int }
        struct DefSpec { let global: UInt16; let isBigEndian: Bool; let fields: [FieldSpec]; let devBytes: Int }
        struct RawRecord { let timestamp: UInt32; let distance: Double?; let speed: Double?; let power: Int?; let elevation: Double; let lat: Double?; let lon: Double? }

        var defs: [UInt8: DefSpec] = [:]
        var records: [RawRecord] = []
        var courseName: String?
        var offset = headerSize

        while offset < payloadEnd {
            let header = bytes[offset]
            offset += 1
            let isCompressed = (header & 0x80) != 0
            let isDefinition = !isCompressed && ((header & 0x40) != 0)

            if isDefinition {
                let hasDev = (header & 0x20) != 0
                let local = header & 0x0F
                guard offset + 5 <= payloadEnd else { throw GhostCodecError.invalidFIT("Truncated definition.") }
                offset += 1
                let isBigEndian = bytes[offset] == 1
                offset += 1
                let global = readUInt16(bytes, offset: offset, bigEndian: isBigEndian)
                offset += 2
                let fieldCount = Int(bytes[offset])
                offset += 1
                guard offset + fieldCount * 3 <= payloadEnd else { throw GhostCodecError.invalidFIT("Truncated field defs.") }
                var fields: [FieldSpec] = []
                fields.reserveCapacity(fieldCount)
                for _ in 0..<fieldCount {
                    fields.append(FieldSpec(num: bytes[offset], size: Int(bytes[offset + 1])))
                    offset += 3
                }
                var devBytes = 0
                if hasDev {
                    guard offset + 1 <= payloadEnd else { throw GhostCodecError.invalidFIT("Truncated dev fields.") }
                    let devCount = Int(bytes[offset])
                    offset += 1
                    guard offset + devCount * 3 <= payloadEnd else { throw GhostCodecError.invalidFIT("Truncated dev defs.") }
                    for _ in 0..<devCount {
                        devBytes += Int(bytes[offset + 1])
                        offset += 3
                    }
                }
                defs[local] = DefSpec(global: global, isBigEndian: isBigEndian, fields: fields, devBytes: devBytes)
            } else {
                let local: UInt8 = isCompressed ? ((header >> 5) & 0x03) : (header & 0x0F)
                guard let def = defs[local] else {
                    throw GhostCodecError.invalidFIT("Missing definition for local message \(local).")
                }
                let size = def.fields.reduce(0) { $0 + $1.size } + def.devBytes
                guard offset + size <= payloadEnd else {
                    throw GhostCodecError.invalidFIT("Truncated data message.")
                }
                var ranges: [UInt8: Range<Int>] = [:]
                for f in def.fields {
                    ranges[f.num] = offset..<(offset + f.size)
                    offset += f.size
                }
                offset += def.devBytes

                if def.global == 31, let r = ranges[5], !r.isEmpty {
                    let trimmed = bytes[r].prefix { $0 != 0 }
                    let str = String(bytes: trimmed, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines)
                    if let str, !str.isEmpty { courseName = str }
                } else if def.global == 20, let tsRange = ranges[253], tsRange.count >= 4 {
                    let ts = readUInt32(bytes, offset: tsRange.lowerBound, bigEndian: def.isBigEndian)
                    guard ts != UInt32.max else { continue }

                    var dist: Double?
                    if let r = ranges[5], r.count >= 4 {
                        let raw = readUInt32(bytes, offset: r.lowerBound, bigEndian: def.isBigEndian)
                        if raw != UInt32.max { dist = Double(raw) / 100.0 }
                    }
                    var speed: Double?
                    if let r = ranges[73], r.count >= 4 {
                        let raw = readUInt32(bytes, offset: r.lowerBound, bigEndian: def.isBigEndian)
                        if raw != UInt32.max { speed = Double(raw) / 1000.0 }
                    } else if let r = ranges[6], r.count >= 2 {
                        let raw = readUInt16(bytes, offset: r.lowerBound, bigEndian: def.isBigEndian)
                        if raw != UInt16.max { speed = Double(raw) / 1000.0 }
                    }
                    var power: Int?
                    if let r = ranges[7], r.count >= 2 {
                        let raw = readUInt16(bytes, offset: r.lowerBound, bigEndian: def.isBigEndian)
                        if raw != UInt16.max { power = Int(raw) }
                    }
                    var elev = 0.0
                    if let r = ranges[78], r.count >= 4 {
                        let raw = readUInt32(bytes, offset: r.lowerBound, bigEndian: def.isBigEndian)
                        if raw != UInt32.max { elev = Double(raw) / 5.0 - 500.0 }
                    } else if let r = ranges[2], r.count >= 2 {
                        let raw = readUInt16(bytes, offset: r.lowerBound, bigEndian: def.isBigEndian)
                        if raw != UInt16.max { elev = Double(raw) / 5.0 - 500.0 }
                    }
                    var lat: Double?
                    var lon: Double?
                    if let r = ranges[0], r.count >= 4 {
                        let raw = Int32(bitPattern: readUInt32(bytes, offset: r.lowerBound, bigEndian: def.isBigEndian))
                        if raw != Int32.max && raw != Int32.min {
                            lat = Double(raw) * 180.0 / 2_147_483_648.0
                        }
                    }
                    if let r = ranges[1], r.count >= 4 {
                        let raw = Int32(bitPattern: readUInt32(bytes, offset: r.lowerBound, bigEndian: def.isBigEndian))
                        if raw != Int32.max && raw != Int32.min {
                            lon = Double(raw) * 180.0 / 2_147_483_648.0
                        }
                    }
                    records.append(RawRecord(timestamp: ts, distance: dist, speed: speed, power: power, elevation: elev, lat: lat, lon: lon))
                }
            }
        }

        guard records.count >= 2 else {
            throw GhostCodecError.tooFewSamples
        }

        let startTS = records[0].timestamp
        var samples: [GhostSample] = []
        samples.reserveCapacity(records.count)
        var cumulativeDist = 0.0
        var powerSum = 0
        var powerCount = 0

        for i in 0..<records.count {
            let rec = records[i]
            let elapsed = rec.timestamp >= startTS ? Double(rec.timestamp - startTS) : 0.0
            let dist: Double
            if let d = rec.distance {
                dist = max(cumulativeDist, d)
                cumulativeDist = dist
            } else if i > 0, let la = records[i - 1].lat, let lo = records[i - 1].lon, let lb = rec.lat, let lc = rec.lon {
                cumulativeDist += RouteEngine.haversineMeters(lat1: la, lon1: lo, lat2: lb, lon2: lc)
                dist = cumulativeDist
            } else {
                dist = cumulativeDist
            }

            let speed: Double
            if let s = rec.speed {
                speed = s
            } else if let prev = samples.last, elapsed > prev.elapsedSeconds {
                speed = max(0, (dist - prev.distanceMeters) / (elapsed - prev.elapsedSeconds))
            } else {
                speed = 0
            }

            if let p = rec.power {
                powerSum += p
                powerCount += 1
            }

            samples.append(GhostSample(
                distanceMeters: dist,
                elapsedSeconds: elapsed,
                powerWatts: rec.power,
                speedMPS: speed,
                elevationMeters: rec.elevation
            ))
        }

        guard let last = samples.last, last.elapsedSeconds > 0 else {
            throw GhostCodecError.missingTimestamps
        }

        let startDate = Date(timeIntervalSince1970: Double(startTS) + FITFileEncoder.garminEpochOffset)
        let avgWatts = powerCount > 0 ? Int((Double(powerSum) / Double(powerCount)).rounded()) : nil

        return GhostTrack(
            id: "fit-ghost-\(UUID().uuidString.prefix(8).lowercased())",
            name: courseName ?? fallbackName,
            source: .importedFile,
            routeId: nil,
            routeName: nil,
            segmentId: nil,
            segmentName: nil,
            createdAt: startDate,
            totalDistanceMeters: cumulativeDist,
            totalElapsedSeconds: last.elapsedSeconds,
            averagePowerWatts: avgWatts,
            samples: samples,
            startOffsetMeters: 0.0
        )
    }

    // MARK: - Binary Helpers

    private static func readUInt16(_ bytes: [UInt8], offset: Int, bigEndian: Bool) -> UInt16 {
        bigEndian
            ? (UInt16(bytes[offset]) << 8) | UInt16(bytes[offset + 1])
            : UInt16(bytes[offset]) | (UInt16(bytes[offset + 1]) << 8)
    }

    private static func readUInt32(_ bytes: [UInt8], offset: Int, bigEndian: Bool) -> UInt32 {
        if bigEndian {
            return (UInt32(bytes[offset]) << 24)
                | (UInt32(bytes[offset + 1]) << 16)
                | (UInt32(bytes[offset + 2]) << 8)
                | UInt32(bytes[offset + 3])
        } else {
            return UInt32(bytes[offset])
                | (UInt32(bytes[offset + 1]) << 8)
                | (UInt32(bytes[offset + 2]) << 16)
                | (UInt32(bytes[offset + 3]) << 24)
        }
    }
}

private final class TimedGPXDelegate: NSObject, XMLParserDelegate {
    struct RawPoint {
        let latitude: Double
        let longitude: Double
        var elevation: Double
        var time: Date?
        var powerWatts: Int?
    }

    var trackName: String?
    var points: [RawPoint] = []

    private var currentText = ""
    private var inTrackPoint = false
    private var currentLat: Double?
    private var currentLon: Double?
    private var currentEle: Double = 0
    private var currentTime: Date?
    private var currentPower: Int?

    private static let isoWithFrac: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()

    private static let isoBasic: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        return f
    }()

    func parser(
        _ parser: XMLParser,
        didStartElement elementName: String,
        namespaceURI: String?,
        qualifiedName qName: String?,
        attributes attributeDict: [String: String] = [:]
    ) {
        currentText = ""
        let tag = elementName.lowercased()
        if tag == "trkpt" {
            inTrackPoint = true
            currentLat = attributeDict["lat"].flatMap(Double.init)
            currentLon = attributeDict["lon"].flatMap(Double.init)
            currentEle = 0
            currentTime = nil
            currentPower = nil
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
        } else if inTrackPoint {
            if tag == "ele" {
                currentEle = Double(trimmed) ?? 0
            } else if tag == "time" {
                currentTime = Self.isoWithFrac.date(from: trimmed) ?? Self.isoBasic.date(from: trimmed)
            } else if tag == "power" || tag.hasSuffix(":watts") || tag == "watts" {
                currentPower = Double(trimmed).map { Int($0.rounded()) }
            } else if tag == "trkpt" {
                if let lat = currentLat, let lon = currentLon {
                    points.append(RawPoint(
                        latitude: lat,
                        longitude: lon,
                        elevation: currentEle,
                        time: currentTime,
                        powerWatts: currentPower
                    ))
                }
                inTrackPoint = false
            }
        }
        currentText = ""
    }
}
