import Foundation

enum FITDecoderError: LocalizedError, Equatable {
    case tooShort
    case invalidHeader
    case invalidSignature
    case crcMismatch
    case unsupportedArchitecture
    case tooFewTrackPoints

    var errorDescription: String? {
        switch self {
        case .tooShort:
            return "The FIT file is truncated or too short to be valid."
        case .invalidHeader:
            return "The FIT file header size is invalid."
        case .invalidSignature:
            return "The file is missing a valid .FIT signature."
        case .crcMismatch:
            return "The FIT file failed its CRC-16 integrity check."
        case .unsupportedArchitecture:
            return "The FIT file uses an unsupported byte architecture."
        case .tooFewTrackPoints:
            return "The FIT file must contain at least 2 valid GPS track points."
        }
    }
}

struct DecodedFITSummary: Sendable, Equatable {
    let fileType: UInt8?
    let manufacturerID: UInt16?
    let productID: UInt16?
    let courseName: String?
    let recordCount: Int
    let deviceInfoCount: Int
    let sport: UInt8?
    let subSport: UInt8?
    let totalDistanceMeters: Double?
    let totalAscentMeters: Double?
}

/// Pure-Swift binary Garmin FIT 2.0 course and activity decoder.
enum FITFileDecoder {
    private struct FieldSpec {
        let num: UInt8
        let size: Int
        let baseType: UInt8
    }

    private struct DefSpec {
        let globalMessageNum: UInt16
        let isBigEndian: Bool
        let fields: [FieldSpec]
        let devPayloadBytes: Int
    }

    private struct RawTrackPoint {
        let latitude: Double
        let longitude: Double
        let elevationMeters: Double
        let distanceMeters: Double?
    }

    private struct ParsedContent {
        var fileType: UInt8?
        var manufacturerID: UInt16?
        var productID: UInt16?
        var courseName: String?
        var recordCount: Int = 0
        var deviceInfoCount: Int = 0
        var sport: UInt8?
        var subSport: UInt8?
        var totalDistanceMeters: Double?
        var totalAscentMeters: Double?
        var trackPoints: [RawTrackPoint] = []
    }

    // MARK: - Public API

    static func inspectMetadata(data: Data) throws -> DecodedFITSummary {
        let parsed = try parseBinary(data: data)
        return DecodedFITSummary(
            fileType: parsed.fileType,
            manufacturerID: parsed.manufacturerID,
            productID: parsed.productID,
            courseName: parsed.courseName,
            recordCount: parsed.recordCount,
            deviceInfoCount: parsed.deviceInfoCount,
            sport: parsed.sport,
            subSport: parsed.subSport,
            totalDistanceMeters: parsed.totalDistanceMeters,
            totalAscentMeters: parsed.totalAscentMeters
        )
    }

    static func parseRoute(
        data: Data,
        fallbackName: String = "Imported FIT Route",
        surfaceType: SurfaceType = .pavedSmooth
    ) throws -> TrailRoute {
        let parsed = try parseBinary(data: data)
        let rawPoints = parsed.trackPoints
        guard rawPoints.count >= 2 else {
            throw FITDecoderError.tooFewTrackPoints
        }

        // Deduplicate nearly identical consecutive points (matching GPXParser behavior)
        var filtered: [RawTrackPoint] = [rawPoints[0]]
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
            throw FITDecoderError.tooFewTrackPoints
        }

        var distances: [Double] = [0.0]
        distances.reserveCapacity(filtered.count)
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

        let cleanName: String
        if let name = parsed.courseName?.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty {
            cleanName = name
        } else {
            cleanName = fallbackName
        }

        let slug = "fit_" + UUID().uuidString.prefix(8).lowercased()

        return TrailRoute(
            id: slug,
            name: cleanName,
            region: "Imported FIT",
            subtitle: String(format: "%.1f km • %.0f m gain", totalDist / 1000.0, totalGain),
            description: "Custom route imported from a Garmin FIT file.",
            difficulty: difficulty,
            surfaceType: surfaceType,
            elevationSource: "FIT Course",
            totalDistanceMeters: totalDist,
            totalElevationGainMeters: totalGain,
            totalElevationLossMeters: totalLoss,
            maxGradePercent: maxGrade == -100.0 ? 0.0 : maxGrade,
            averageGradePercent: avgGrade,
            isCustom: true,
            points: points
        )
    }

    static func parseRoute(
        url: URL,
        surfaceType: SurfaceType = .pavedSmooth
    ) throws -> TrailRoute {
        let data = try Data(contentsOf: url)
        let fallback = url.deletingPathExtension().lastPathComponent
            .replacingOccurrences(of: "_", with: " ")
            .replacingOccurrences(of: "-", with: " ")
        return try parseRoute(data: data, fallbackName: fallback, surfaceType: surfaceType)
    }

    // MARK: - Binary Decoder

    private static func parseBinary(data: Data) throws -> ParsedContent {
        let bytes = [UInt8](data)
        guard bytes.count >= 14 else {
            throw FITDecoderError.tooShort
        }

        let headerSize = Int(bytes[0])
        guard headerSize == 12 || headerSize == 14 else {
            throw FITDecoderError.invalidHeader
        }
        guard headerSize + 2 <= bytes.count else {
            throw FITDecoderError.tooShort
        }

        // Verify ".FIT" signature at bytes 8..<12
        let signature = Array(".FIT".utf8)
        guard bytes[8..<12].elementsEqual(signature) else {
            throw FITDecoderError.invalidSignature
        }

        // Verify header CRC-16 when headerSize == 14 and header CRC != 0
        if headerSize == 14 {
            let headerCRC = readUInt16(bytes, offset: 12, bigEndian: false)
            if headerCRC != 0 {
                let expectedHeaderCRC = FITFileEncoder.crc16(bytes[0..<12])
                if headerCRC != expectedHeaderCRC {
                    throw FITDecoderError.crcMismatch
                }
            }
        }

        let dataSize = Int(readUInt32(bytes, offset: 4, bigEndian: false))
        let payloadEnd = headerSize + dataSize
        guard dataSize >= 0, payloadEnd + 2 <= bytes.count else {
            throw FITDecoderError.tooShort
        }

        // Verify trailing file CRC-16 over header + payload
        let expectedFileCRC = FITFileEncoder.crc16(bytes[0..<payloadEnd])
        let actualFileCRC = readUInt16(bytes, offset: payloadEnd, bigEndian: false)
        guard actualFileCRC == expectedFileCRC else {
            throw FITDecoderError.crcMismatch
        }

        var defs: [UInt8: DefSpec] = [:]
        var result = ParsedContent()
        var offset = headerSize

        while offset < payloadEnd {
            let header = bytes[offset]
            offset += 1

            let isCompressedTimestamp = (header & 0x80) != 0
            let isDefinition = !isCompressedTimestamp && ((header & 0x40) != 0)

            if isDefinition {
                let hasDeveloperData = (header & 0x20) != 0
                let local = header & 0x0F

                guard offset + 5 <= payloadEnd else { throw FITDecoderError.tooShort }
                offset += 1 // reserved
                let arch = bytes[offset]
                offset += 1
                guard arch == 0 || arch == 1 else {
                    throw FITDecoderError.unsupportedArchitecture
                }
                let isBigEndian = (arch == 1)

                let globalNum = readUInt16(bytes, offset: offset, bigEndian: isBigEndian)
                offset += 2
                let fieldCount = Int(bytes[offset])
                offset += 1

                guard offset + fieldCount * 3 <= payloadEnd else { throw FITDecoderError.tooShort }
                var fields: [FieldSpec] = []
                fields.reserveCapacity(fieldCount)
                for _ in 0..<fieldCount {
                    fields.append(FieldSpec(
                        num: bytes[offset],
                        size: Int(bytes[offset + 1]),
                        baseType: bytes[offset + 2]
                    ))
                    offset += 3
                }

                var devPayloadBytes = 0
                if hasDeveloperData {
                    guard offset + 1 <= payloadEnd else { throw FITDecoderError.tooShort }
                    let devFieldCount = Int(bytes[offset])
                    offset += 1
                    guard offset + devFieldCount * 3 <= payloadEnd else { throw FITDecoderError.tooShort }
                    for _ in 0..<devFieldCount {
                        devPayloadBytes += Int(bytes[offset + 1])
                        offset += 3
                    }
                }

                defs[local] = DefSpec(
                    globalMessageNum: globalNum,
                    isBigEndian: isBigEndian,
                    fields: fields,
                    devPayloadBytes: devPayloadBytes
                )
            } else {
                let local: UInt8 = isCompressedTimestamp ? ((header >> 5) & 0x03) : (header & 0x0F)
                guard let def = defs[local] else {
                    // Without a definition for this local message type we cannot know its byte size
                    throw FITDecoderError.invalidHeader
                }

                let totalDataSize = def.fields.reduce(0) { $0 + $1.size } + def.devPayloadBytes
                guard offset + totalDataSize <= payloadEnd else {
                    throw FITDecoderError.tooShort
                }

                var fieldRanges: [UInt8: Range<Int>] = [:]
                fieldRanges.reserveCapacity(def.fields.count)
                for f in def.fields {
                    fieldRanges[f.num] = offset..<(offset + f.size)
                    offset += f.size
                }
                offset += def.devPayloadBytes

                handleDataMessage(
                    globalNum: def.globalMessageNum,
                    isBigEndian: def.isBigEndian,
                    bytes: bytes,
                    fieldRanges: fieldRanges,
                    into: &result
                )
            }
        }

        return result
    }

    private static func handleDataMessage(
        globalNum: UInt16,
        isBigEndian: Bool,
        bytes: [UInt8],
        fieldRanges: [UInt8: Range<Int>],
        into result: inout ParsedContent
    ) {
        switch globalNum {
        case 0: // file_id
            if let r = fieldRanges[0], r.count >= 1 {
                result.fileType = bytes[r.lowerBound]
            }
            if let r = fieldRanges[1], r.count >= 2 {
                let val = readUInt16(bytes, offset: r.lowerBound, bigEndian: isBigEndian)
                if val != 0xFFFF { result.manufacturerID = val }
            }
            if let r = fieldRanges[2], r.count >= 2 {
                let val = readUInt16(bytes, offset: r.lowerBound, bigEndian: isBigEndian)
                if val != 0xFFFF { result.productID = val }
            }

        case 31: // course
            if let r = fieldRanges[5], !r.isEmpty {
                let name = decodeFITString(bytes[r])
                if !name.isEmpty {
                    result.courseName = name
                }
            }

        case 20: // record
            result.recordCount += 1

            var latDeg: Double?
            var lonDeg: Double?
            if let r = fieldRanges[0], r.count >= 4 {
                let raw = readInt32(bytes, offset: r.lowerBound, bigEndian: isBigEndian)
                if raw != Int32.max && raw != Int32.min {
                    let deg = Double(raw) * 180.0 / 2_147_483_648.0
                    if (-90.0...90.0).contains(deg) { latDeg = deg }
                }
            }
            if let r = fieldRanges[1], r.count >= 4 {
                let raw = readInt32(bytes, offset: r.lowerBound, bigEndian: isBigEndian)
                if raw != Int32.max && raw != Int32.min {
                    let deg = Double(raw) * 180.0 / 2_147_483_648.0
                    if (-180.0...180.0).contains(deg) { lonDeg = deg }
                }
            }

            guard let lat = latDeg, let lon = lonDeg else { return }

            var elevMeters = 0.0
            if let r = fieldRanges[78], r.count >= 4 {
                let raw = readUInt32(bytes, offset: r.lowerBound, bigEndian: isBigEndian)
                if raw != UInt32.max {
                    elevMeters = Double(raw) / 5.0 - 500.0
                }
            } else if let r = fieldRanges[2], r.count >= 2 {
                let raw = readUInt16(bytes, offset: r.lowerBound, bigEndian: isBigEndian)
                if raw != UInt16.max {
                    elevMeters = Double(raw) / 5.0 - 500.0
                }
            }

            var distMeters: Double?
            if let r = fieldRanges[5], r.count >= 4 {
                let raw = readUInt32(bytes, offset: r.lowerBound, bigEndian: isBigEndian)
                if raw != UInt32.max {
                    distMeters = Double(raw) / 100.0
                }
            }

            result.trackPoints.append(RawTrackPoint(
                latitude: lat,
                longitude: lon,
                elevationMeters: elevMeters,
                distanceMeters: distMeters
            ))

        case 23: // device_info
            result.deviceInfoCount += 1

        case 18: // session
            if let r = fieldRanges[5], r.count >= 1 {
                let v = bytes[r.lowerBound]
                if v != 0xFF { result.sport = v }
            }
            if let r = fieldRanges[6], r.count >= 1 {
                let v = bytes[r.lowerBound]
                if v != 0xFF { result.subSport = v }
            }
            if let r = fieldRanges[9], r.count >= 4 {
                let raw = readUInt32(bytes, offset: r.lowerBound, bigEndian: isBigEndian)
                if raw != UInt32.max {
                    result.totalDistanceMeters = Double(raw) / 100.0
                }
            }
            if let r = fieldRanges[22], r.count >= 2 {
                let raw = readUInt16(bytes, offset: r.lowerBound, bigEndian: isBigEndian)
                if raw != UInt16.max {
                    result.totalAscentMeters = Double(raw)
                }
            }

        default:
            break
        }
    }

    // MARK: - Primitive Readers

    private static func readUInt16(_ bytes: [UInt8], offset: Int, bigEndian: Bool) -> UInt16 {
        if bigEndian {
            return (UInt16(bytes[offset]) << 8) | UInt16(bytes[offset + 1])
        } else {
            return UInt16(bytes[offset]) | (UInt16(bytes[offset + 1]) << 8)
        }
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

    private static func readInt32(_ bytes: [UInt8], offset: Int, bigEndian: Bool) -> Int32 {
        Int32(bitPattern: readUInt32(bytes, offset: offset, bigEndian: bigEndian))
    }

    private static func decodeFITString(_ slice: ArraySlice<UInt8>) -> String {
        let trimmed = slice.prefix { $0 != 0 }
        return String(bytes: trimmed, encoding: .utf8)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }
}
