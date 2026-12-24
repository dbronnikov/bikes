import Foundation

/// Pure-Swift Garmin FIT 2.0 binary file encoder for Strava & third-party exports.
enum FITFileEncoder {
    /// Seconds between Unix epoch (1970-01-01T00:00:00Z) and Garmin FIT epoch (1989-12-31T00:00:00Z).
    static let garminEpochOffset: TimeInterval = 631_065_600
    static let protocolVersion: UInt8 = 0x20 // 2.0
    static let profileVersion: UInt16 = 2140 // 21.40

    private static let crcTable: [UInt16] = [
        0x0000, 0xCC01, 0xD801, 0x1400, 0xF001, 0x3C00, 0x2800, 0xE401,
        0xA001, 0x6C00, 0x7800, 0xB401, 0x5000, 0x9C01, 0x8801, 0x4400
    ]

    struct FieldDef {
        let num: UInt8
        let size: UInt8
        let baseType: UInt8
    }

    static func crc16<C: Collection>(_ bytes: C, initial: UInt16 = 0) -> UInt16 where C.Element == UInt8 {
        var crc = initial
        for byte in bytes {
            var tmp = crcTable[Int(crc & 0x0F)]
            crc = (crc >> 4) & 0x0FFF
            crc = crc ^ tmp ^ crcTable[Int(byte & 0x0F)]

            tmp = crcTable[Int(crc & 0x0F)]
            crc = (crc >> 4) & 0x0FFF
            crc = crc ^ tmp ^ crcTable[Int((byte >> 4) & 0x0F)]
        }
        return crc
    }

    static func garminTimestamp(from date: Date) -> UInt32 {
        let secs = date.timeIntervalSince1970 - garminEpochOffset
        return UInt32(max(0, min(Double(UInt32.max), secs.rounded())))
    }

    static func degreesToSemicircles(_ degrees: Double) -> Int32 {
        let val = (degrees * 2_147_483_648.0 / 180.0).rounded()
        return Int32(max(Double(Int32.min), min(Double(Int32.max), val)))
    }

    static func encode(ride: RideRecord) -> Data {
        var payload = Data()
        payload.reserveCapacity(max(512, ride.samples.count * 34))

        let startTS = garminTimestamp(from: ride.startDate)
        let endTS = garminTimestamp(from: ride.endDate)
        let tzOffset = Int64(TimeZone.current.secondsFromGMT(for: ride.endDate))
        let localEndTS = UInt32(max(0, min(Int64(UInt32.max), Int64(endTS) + tzOffset)))

        // 0: file_id (Global 0)
        appendDefinition(local: 0, global: 0, fields: [
            FieldDef(num: 0, size: 1, baseType: 0x00), // type (enum)
            FieldDef(num: 1, size: 2, baseType: 0x84), // manufacturer (uint16)
            FieldDef(num: 2, size: 2, baseType: 0x84), // product (uint16)
            FieldDef(num: 3, size: 4, baseType: 0x8C), // serial_number (uint32z)
            FieldDef(num: 4, size: 4, baseType: 0x86)  // time_created (uint32)
        ], to: &payload)
        payload.append(0x00) // data header local 0
        payload.append(4)    // file = activity
        appendUInt16LE(255, to: &payload)    // manufacturer = development
        appendUInt16LE(1, to: &payload)      // product = 1
        appendUInt32LE(100_001, to: &payload) // serial_number
        appendUInt32LE(startTS, to: &payload)

        // 1: file_creator (Global 49)
        appendDefinition(local: 1, global: 49, fields: [
            FieldDef(num: 0, size: 2, baseType: 0x84) // software_version (uint16)
        ], to: &payload)
        payload.append(0x01)
        appendUInt16LE(100, to: &payload)

        // 2: event (Global 21) - timer start
        appendDefinition(local: 2, global: 21, fields: [
            FieldDef(num: 253, size: 4, baseType: 0x86), // timestamp
            FieldDef(num: 0, size: 1, baseType: 0x00),   // event (0 = timer)
            FieldDef(num: 1, size: 1, baseType: 0x00),   // event_type (0 = start, 4 = stop_all)
            FieldDef(num: 4, size: 1, baseType: 0x02)    // event_group (uint8)
        ], to: &payload)
        payload.append(0x02)
        appendUInt32LE(startTS, to: &payload)
        payload.append(0) // timer
        payload.append(0) // start
        payload.append(0) // group

        // 3: record (Global 20)
        appendDefinition(local: 3, global: 20, fields: [
            FieldDef(num: 253, size: 4, baseType: 0x86), // timestamp (uint32)
            FieldDef(num: 0, size: 4, baseType: 0x85),   // position_lat (sint32)
            FieldDef(num: 1, size: 4, baseType: 0x85),   // position_long (sint32)
            FieldDef(num: 2, size: 2, baseType: 0x84),   // altitude (uint16, scale 5, offset 500)
            FieldDef(num: 3, size: 1, baseType: 0x02),   // heart_rate (uint8)
            FieldDef(num: 4, size: 1, baseType: 0x02),   // cadence (uint8)
            FieldDef(num: 5, size: 4, baseType: 0x86),   // distance (uint32, scale 100)
            FieldDef(num: 6, size: 2, baseType: 0x84),   // speed (uint16, scale 1000)
            FieldDef(num: 7, size: 2, baseType: 0x84),   // power (uint16)
            FieldDef(num: 9, size: 2, baseType: 0x83),   // grade (sint16, scale 100)
            FieldDef(num: 73, size: 4, baseType: 0x86),  // enhanced_speed (uint32, scale 1000)
            FieldDef(num: 78, size: 4, baseType: 0x86)   // enhanced_altitude (uint32, scale 5, offset 500)
        ], to: &payload)

        for sample in ride.samples {
            let ts = garminTimestamp(from: sample.timestamp)
            let latSemi = degreesToSemicircles(sample.latitude)
            let lonSemi = degreesToSemicircles(sample.longitude)
            let altScaledDouble = max(0, (sample.elevationMeters + 500.0) * 5.0)
            let altU16 = UInt16(min(Double(UInt16.max - 1), altScaledDouble.rounded()))
            let altU32 = UInt32(min(Double(UInt32.max - 1), altScaledDouble.rounded()))
            let hrByte: UInt8 = sample.heartRateBPM.map { UInt8(max(1, min(254, $0))) } ?? 0xFF
            let cadByte = UInt8(max(0, min(254, Int(sample.cadenceRPM.rounded()))))
            let distScaled = UInt32(max(0, min(Double(UInt32.max - 1), (sample.distanceMeters * 100.0).rounded())))
            let spdScaledDouble = max(0, sample.speedMetersPerSecond * 1000.0)
            let spdU16 = UInt16(min(Double(UInt16.max - 1), spdScaledDouble.rounded()))
            let spdU32 = UInt32(min(Double(UInt32.max - 1), spdScaledDouble.rounded()))
            let pwrU16 = UInt16(max(0, min(Int(UInt16.max - 1), sample.powerWatts)))
            let gradeRaw = Int16(max(-32767.0, min(32767.0, (sample.gradePercent * 100.0).rounded())))

            payload.append(0x03)
            appendUInt32LE(ts, to: &payload)
            appendInt32LE(latSemi, to: &payload)
            appendInt32LE(lonSemi, to: &payload)
            appendUInt16LE(altU16, to: &payload)
            payload.append(hrByte)
            payload.append(cadByte)
            appendUInt32LE(distScaled, to: &payload)
            appendUInt16LE(spdU16, to: &payload)
            appendUInt16LE(pwrU16, to: &payload)
            appendInt16LE(gradeRaw, to: &payload)
            appendUInt32LE(spdU32, to: &payload)
            appendUInt32LE(altU32, to: &payload)
        }

        // 2: event - timer stop_all
        payload.append(0x02)
        appendUInt32LE(endTS, to: &payload)
        payload.append(0) // timer
        payload.append(4) // stop_all
        payload.append(0)

        // Common summary values
        let startLat = degreesToSemicircles(ride.samples.first?.latitude ?? 0)
        let startLon = degreesToSemicircles(ride.samples.first?.longitude ?? 0)
        let endLat = degreesToSemicircles(ride.samples.last?.latitude ?? 0)
        let endLon = degreesToSemicircles(ride.samples.last?.longitude ?? 0)
        let elapsedMs = UInt32(max(0, min(Double(UInt32.max - 1), (ride.elapsedSeconds * 1000.0).rounded())))
        let timerMs = UInt32(max(0, min(Double(UInt32.max - 1), (ride.movingSeconds * 1000.0).rounded())))
        let totalDistCm = UInt32(max(0, min(Double(UInt32.max - 1), (ride.totalDistanceMeters * 100.0).rounded())))
        let totalCal = UInt16(max(0, min(Double(UInt16.max - 1), ride.totalCalories.rounded())))
        let avgSpd = UInt16(max(0, min(Double(UInt16.max - 1), (ride.averageSpeedMPS * 1000.0).rounded())))
        let maxSpd = UInt16(max(0, min(Double(UInt16.max - 1), (ride.maxSpeedMPS * 1000.0).rounded())))
        let avgHR: UInt8 = ride.averageHeartRateBPM.map { UInt8(max(1, min(254, $0))) } ?? 0xFF
        let maxHR: UInt8 = ride.maxHeartRateBPM.map { UInt8(max(1, min(254, $0))) } ?? 0xFF
        let avgCad = UInt8(max(0, min(254, Int(ride.averageCadenceRPM.rounded()))))
        let maxCad = UInt8(max(0, min(254, Int(ride.maxCadenceRPM.rounded()))))
        let avgPwr = UInt16(max(0, min(Int(UInt16.max - 1), ride.averagePowerWatts)))
        let maxPwr = UInt16(max(0, min(Int(UInt16.max - 1), ride.maxPowerWatts)))
        let totalAscent = UInt16(max(0, min(Double(UInt16.max - 1), ride.totalElevationGainMeters.rounded())))
        let totalDescent = UInt16(max(0, min(Double(UInt16.max - 1), ride.totalElevationLossMeters.rounded())))
        let normPwr = UInt16(max(0, min(Int(UInt16.max - 1), ride.normalizedPowerWatts)))

        // 4: lap (Global 19) — NOTE: avg_power=19, max_power=20, total_ascent=21, total_descent=22
        appendDefinition(local: 4, global: 19, fields: [
            FieldDef(num: 254, size: 2, baseType: 0x84), // message_index
            FieldDef(num: 253, size: 4, baseType: 0x86), // timestamp
            FieldDef(num: 2, size: 4, baseType: 0x86),   // start_time
            FieldDef(num: 3, size: 4, baseType: 0x85),   // start_position_lat
            FieldDef(num: 4, size: 4, baseType: 0x85),   // start_position_long
            FieldDef(num: 5, size: 4, baseType: 0x85),   // end_position_lat
            FieldDef(num: 6, size: 4, baseType: 0x85),   // end_position_long
            FieldDef(num: 7, size: 4, baseType: 0x86),   // total_elapsed_time
            FieldDef(num: 8, size: 4, baseType: 0x86),   // total_timer_time
            FieldDef(num: 9, size: 4, baseType: 0x86),   // total_distance
            FieldDef(num: 11, size: 2, baseType: 0x84),  // total_calories
            FieldDef(num: 13, size: 2, baseType: 0x84),  // avg_speed
            FieldDef(num: 14, size: 2, baseType: 0x84),  // max_speed
            FieldDef(num: 15, size: 1, baseType: 0x02),  // avg_heart_rate
            FieldDef(num: 16, size: 1, baseType: 0x02),  // max_heart_rate
            FieldDef(num: 17, size: 1, baseType: 0x02),  // avg_cadence
            FieldDef(num: 18, size: 1, baseType: 0x02),  // max_cadence
            FieldDef(num: 19, size: 2, baseType: 0x84),  // avg_power
            FieldDef(num: 20, size: 2, baseType: 0x84),  // max_power
            FieldDef(num: 21, size: 2, baseType: 0x84),  // total_ascent
            FieldDef(num: 22, size: 2, baseType: 0x84),  // total_descent
            FieldDef(num: 28, size: 1, baseType: 0x00)   // lap_trigger (7 = session_end)
        ], to: &payload)
        payload.append(0x04)
        appendUInt16LE(0, to: &payload)
        appendUInt32LE(endTS, to: &payload)
        appendUInt32LE(startTS, to: &payload)
        appendInt32LE(startLat, to: &payload)
        appendInt32LE(startLon, to: &payload)
        appendInt32LE(endLat, to: &payload)
        appendInt32LE(endLon, to: &payload)
        appendUInt32LE(elapsedMs, to: &payload)
        appendUInt32LE(timerMs, to: &payload)
        appendUInt32LE(totalDistCm, to: &payload)
        appendUInt16LE(totalCal, to: &payload)
        appendUInt16LE(avgSpd, to: &payload)
        appendUInt16LE(maxSpd, to: &payload)
        payload.append(avgHR)
        payload.append(maxHR)
        payload.append(avgCad)
        payload.append(maxCad)
        appendUInt16LE(avgPwr, to: &payload)
        appendUInt16LE(maxPwr, to: &payload)
        appendUInt16LE(totalAscent, to: &payload)
        appendUInt16LE(totalDescent, to: &payload)
        payload.append(7) // session_end

        // 5: session (Global 18) — NOTE: avg_power=20, max_power=21, total_ascent=22, total_descent=23
        appendDefinition(local: 5, global: 18, fields: [
            FieldDef(num: 254, size: 2, baseType: 0x84), // message_index
            FieldDef(num: 253, size: 4, baseType: 0x86), // timestamp
            FieldDef(num: 2, size: 4, baseType: 0x86),   // start_time
            FieldDef(num: 5, size: 1, baseType: 0x00),   // sport (2 = cycling)
            FieldDef(num: 6, size: 1, baseType: 0x00),   // sub_sport (58 = virtual_activity)
            FieldDef(num: 7, size: 4, baseType: 0x86),   // total_elapsed_time
            FieldDef(num: 8, size: 4, baseType: 0x86),   // total_timer_time
            FieldDef(num: 9, size: 4, baseType: 0x86),   // total_distance
            FieldDef(num: 11, size: 2, baseType: 0x84),  // total_calories
            FieldDef(num: 14, size: 2, baseType: 0x84),  // avg_speed
            FieldDef(num: 15, size: 2, baseType: 0x84),  // max_speed
            FieldDef(num: 16, size: 1, baseType: 0x02),  // avg_heart_rate
            FieldDef(num: 17, size: 1, baseType: 0x02),  // max_heart_rate
            FieldDef(num: 18, size: 1, baseType: 0x02),  // avg_cadence
            FieldDef(num: 19, size: 1, baseType: 0x02),  // max_cadence
            FieldDef(num: 20, size: 2, baseType: 0x84),  // avg_power
            FieldDef(num: 21, size: 2, baseType: 0x84),  // max_power
            FieldDef(num: 22, size: 2, baseType: 0x84),  // total_ascent
            FieldDef(num: 23, size: 2, baseType: 0x84),  // total_descent
            FieldDef(num: 25, size: 2, baseType: 0x84),  // first_lap_index
            FieldDef(num: 26, size: 2, baseType: 0x84),  // num_laps
            FieldDef(num: 34, size: 2, baseType: 0x84)   // normalized_power
        ], to: &payload)
        payload.append(0x05)
        appendUInt16LE(0, to: &payload)
        appendUInt32LE(endTS, to: &payload)
        appendUInt32LE(startTS, to: &payload)
        payload.append(2)  // cycling
        payload.append(58) // virtual_activity
        appendUInt32LE(elapsedMs, to: &payload)
        appendUInt32LE(timerMs, to: &payload)
        appendUInt32LE(totalDistCm, to: &payload)
        appendUInt16LE(totalCal, to: &payload)
        appendUInt16LE(avgSpd, to: &payload)
        appendUInt16LE(maxSpd, to: &payload)
        payload.append(avgHR)
        payload.append(maxHR)
        payload.append(avgCad)
        payload.append(maxCad)
        appendUInt16LE(avgPwr, to: &payload)
        appendUInt16LE(maxPwr, to: &payload)
        appendUInt16LE(totalAscent, to: &payload)
        appendUInt16LE(totalDescent, to: &payload)
        appendUInt16LE(0, to: &payload)
        appendUInt16LE(1, to: &payload)
        appendUInt16LE(normPwr, to: &payload)

        // 6: activity (Global 34)
        appendDefinition(local: 6, global: 34, fields: [
            FieldDef(num: 253, size: 4, baseType: 0x86), // timestamp
            FieldDef(num: 0, size: 4, baseType: 0x86),   // total_timer_time
            FieldDef(num: 1, size: 2, baseType: 0x84),   // num_sessions
            FieldDef(num: 2, size: 1, baseType: 0x00),   // type (0 = manual)
            FieldDef(num: 3, size: 1, baseType: 0x00),   // event (26 = activity)
            FieldDef(num: 4, size: 1, baseType: 0x00),   // event_type (1 = stop)
            FieldDef(num: 5, size: 4, baseType: 0x86)    // local_timestamp
        ], to: &payload)
        payload.append(0x06)
        appendUInt32LE(endTS, to: &payload)
        appendUInt32LE(timerMs, to: &payload)
        appendUInt16LE(1, to: &payload)
        payload.append(0)  // manual
        payload.append(26) // activity
        payload.append(1)  // stop
        appendUInt32LE(localEndTS, to: &payload)

        // 7: device_info (Global 23) — emitted ONLY when connectedDevices is non-empty
        // to preserve exact message set compatibility for rides without recorded device metadata.
        if let devices = ride.connectedDevices, !devices.isEmpty {
            appendDefinition(local: 7, global: 23, fields: [
                FieldDef(num: 253, size: 4, baseType: 0x86), // timestamp (uint32)
                FieldDef(num: 0, size: 1, baseType: 0x02),   // device_index (uint8)
                FieldDef(num: 2, size: 2, baseType: 0x84),   // manufacturer (uint16)
                FieldDef(num: 4, size: 2, baseType: 0x84),   // product (uint16)
                FieldDef(num: 5, size: 2, baseType: 0x84)    // software_version (uint16, scale 100)
            ], to: &payload)
            for (index, device) in devices.enumerated() {
                payload.append(0x07)
                appendUInt32LE(startTS, to: &payload)
                payload.append(UInt8(min(254, index)))
                appendUInt16LE(device.fitManufacturerID ?? 255, to: &payload)
                appendUInt16LE(0xFFFF, to: &payload) // product unknown
                appendUInt16LE(parseFirmwareVersionScaled(device.firmwareVersion), to: &payload)
            }
        }

        return finalizeFITFile(payload: payload)
    }

    /// Encodes a TrailRoute as a valid binary Garmin FIT 2.0 Course file (file type 6).
    static func encodeCourse(route: TrailRoute) -> Data {
        var payload = Data()
        payload.reserveCapacity(max(256, route.points.count * 28))

        let startDate = Date(timeIntervalSince1970: 1_750_000_000)
        let startTS = garminTimestamp(from: startDate)

        // 0: file_id (Global 0) — type 6 = course
        appendDefinition(local: 0, global: 0, fields: [
            FieldDef(num: 0, size: 1, baseType: 0x00), // type (enum)
            FieldDef(num: 1, size: 2, baseType: 0x84), // manufacturer (uint16)
            FieldDef(num: 2, size: 2, baseType: 0x84), // product (uint16)
            FieldDef(num: 3, size: 4, baseType: 0x8C), // serial_number (uint32z)
            FieldDef(num: 4, size: 4, baseType: 0x86)  // time_created (uint32)
        ], to: &payload)
        payload.append(0x00)
        payload.append(6) // file = course
        appendUInt16LE(255, to: &payload)     // development
        appendUInt16LE(1, to: &payload)       // product
        appendUInt32LE(100_001, to: &payload) // serial_number
        appendUInt32LE(startTS, to: &payload)

        // 1: course (Global 31)
        let nameByteCount = 32
        appendDefinition(local: 1, global: 31, fields: [
            FieldDef(num: 5, size: UInt8(nameByteCount), baseType: 0x07), // name (string, null-padded)
            FieldDef(num: 4, size: 1, baseType: 0x00)                     // sport (enum: 2 = cycling)
        ], to: &payload)
        payload.append(0x01)
        appendFixedUTF8String(route.name, length: nameByteCount, to: &payload)
        payload.append(2) // cycling

        // 2: event (Global 21) — timer start
        appendDefinition(local: 2, global: 21, fields: [
            FieldDef(num: 253, size: 4, baseType: 0x86), // timestamp
            FieldDef(num: 0, size: 1, baseType: 0x00),   // event (0 = timer)
            FieldDef(num: 1, size: 1, baseType: 0x00),   // event_type (0 = start, 4 = stop_all)
            FieldDef(num: 4, size: 1, baseType: 0x02)    // event_group (uint8)
        ], to: &payload)
        payload.append(0x02)
        appendUInt32LE(startTS, to: &payload)
        payload.append(0)
        payload.append(0)
        payload.append(0)

        // 3: record (Global 20)
        appendDefinition(local: 3, global: 20, fields: [
            FieldDef(num: 253, size: 4, baseType: 0x86), // timestamp (uint32)
            FieldDef(num: 0, size: 4, baseType: 0x85),   // position_lat (sint32)
            FieldDef(num: 1, size: 4, baseType: 0x85),   // position_long (sint32)
            FieldDef(num: 2, size: 2, baseType: 0x84),   // altitude (uint16, scale 5, offset 500)
            FieldDef(num: 5, size: 4, baseType: 0x86),   // distance (uint32, scale 100)
            FieldDef(num: 9, size: 2, baseType: 0x83),   // grade (sint16, scale 100)
            FieldDef(num: 78, size: 4, baseType: 0x86)   // enhanced_altitude (uint32, scale 5, offset 500)
        ], to: &payload)

        var elapsedSeconds = 0.0
        var prevDist = 0.0
        for (i, pt) in route.points.enumerated() {
            if i > 0 {
                let dSeg = max(0, pt.distanceMeters - prevDist)
                elapsedSeconds += max(1.0, dSeg / 7.0)
            }
            prevDist = pt.distanceMeters

            let ts = garminTimestamp(from: startDate.addingTimeInterval(elapsedSeconds))
            let latSemi = degreesToSemicircles(pt.latitude)
            let lonSemi = degreesToSemicircles(pt.longitude)
            let altScaledDouble = max(0, (pt.elevationMeters + 500.0) * 5.0)
            let altU16 = UInt16(min(Double(UInt16.max - 1), altScaledDouble.rounded()))
            let altU32 = UInt32(min(Double(UInt32.max - 1), altScaledDouble.rounded()))
            let distScaled = UInt32(max(0, min(Double(UInt32.max - 1), (pt.distanceMeters * 100.0).rounded())))
            let gradeRaw = Int16(max(-32767.0, min(32767.0, (pt.gradePercent * 100.0).rounded())))

            payload.append(0x03)
            appendUInt32LE(ts, to: &payload)
            appendInt32LE(latSemi, to: &payload)
            appendInt32LE(lonSemi, to: &payload)
            appendUInt16LE(altU16, to: &payload)
            appendUInt32LE(distScaled, to: &payload)
            appendInt16LE(gradeRaw, to: &payload)
            appendUInt32LE(altU32, to: &payload)
        }

        let endTS = garminTimestamp(from: startDate.addingTimeInterval(elapsedSeconds))

        // 2: event — timer stop_all
        payload.append(0x02)
        appendUInt32LE(endTS, to: &payload)
        payload.append(0)
        payload.append(4)
        payload.append(0)

        // 4: lap (Global 19)
        let startLat = degreesToSemicircles(route.points.first?.latitude ?? 0)
        let startLon = degreesToSemicircles(route.points.first?.longitude ?? 0)
        let endLat = degreesToSemicircles(route.points.last?.latitude ?? 0)
        let endLon = degreesToSemicircles(route.points.last?.longitude ?? 0)
        let elapsedMs = UInt32(max(0, min(Double(UInt32.max - 1), (elapsedSeconds * 1000.0).rounded())))
        let totalDistCm = UInt32(max(0, min(Double(UInt32.max - 1), (route.totalDistanceMeters * 100.0).rounded())))
        let totalAscent = UInt16(max(0, min(Double(UInt16.max - 1), route.totalElevationGainMeters.rounded())))
        let totalDescent = UInt16(max(0, min(Double(UInt16.max - 1), route.totalElevationLossMeters.rounded())))

        appendDefinition(local: 4, global: 19, fields: [
            FieldDef(num: 254, size: 2, baseType: 0x84), // message_index
            FieldDef(num: 253, size: 4, baseType: 0x86), // timestamp
            FieldDef(num: 2, size: 4, baseType: 0x86),   // start_time
            FieldDef(num: 3, size: 4, baseType: 0x85),   // start_position_lat
            FieldDef(num: 4, size: 4, baseType: 0x85),   // start_position_long
            FieldDef(num: 5, size: 4, baseType: 0x85),   // end_position_lat
            FieldDef(num: 6, size: 4, baseType: 0x85),   // end_position_long
            FieldDef(num: 7, size: 4, baseType: 0x86),   // total_elapsed_time
            FieldDef(num: 8, size: 4, baseType: 0x86),   // total_timer_time
            FieldDef(num: 9, size: 4, baseType: 0x86),   // total_distance
            FieldDef(num: 21, size: 2, baseType: 0x84),  // total_ascent
            FieldDef(num: 22, size: 2, baseType: 0x84)   // total_descent
        ], to: &payload)
        payload.append(0x04)
        appendUInt16LE(0, to: &payload)
        appendUInt32LE(endTS, to: &payload)
        appendUInt32LE(startTS, to: &payload)
        appendInt32LE(startLat, to: &payload)
        appendInt32LE(startLon, to: &payload)
        appendInt32LE(endLat, to: &payload)
        appendInt32LE(endLon, to: &payload)
        appendUInt32LE(elapsedMs, to: &payload)
        appendUInt32LE(elapsedMs, to: &payload)
        appendUInt32LE(totalDistCm, to: &payload)
        appendUInt16LE(totalAscent, to: &payload)
        appendUInt16LE(totalDescent, to: &payload)

        return finalizeFITFile(payload: payload)
    }

    // MARK: - Binary Encoding Helpers

    private static func finalizeFITFile(payload: Data) -> Data {
        var header = Data()
        header.reserveCapacity(14)
        header.append(14)
        header.append(protocolVersion)
        appendUInt16LE(profileVersion, to: &header)
        appendUInt32LE(UInt32(payload.count), to: &header)
        header.append(contentsOf: Array(".FIT".utf8))
        let headerCRC = crc16(header)
        appendUInt16LE(headerCRC, to: &header)

        var file = Data()
        file.reserveCapacity(14 + payload.count + 2)
        file.append(header)
        file.append(payload)
        let fileCRC = crc16(file)
        appendUInt16LE(fileCRC, to: &file)
        return file
    }

    private static func appendFixedUTF8String(_ value: String, length: Int, to data: inout Data) {
        let utf8 = Array(value.utf8)
        let maxContent = max(0, length - 1) // Reserve trailing null byte
        if utf8.count <= maxContent {
            data.append(contentsOf: utf8)
            data.append(contentsOf: repeatElement(UInt8(0), count: length - utf8.count))
        } else {
            data.append(contentsOf: utf8.prefix(maxContent))
            data.append(0)
        }
    }

    private static func parseFirmwareVersionScaled(_ version: String?) -> UInt16 {
        guard let version, !version.isEmpty else { return 0xFFFF }
        let parts = version.split(separator: ".")
        guard let major = parts.first.flatMap({ Int($0.filter(\.isNumber)) }) else {
            return 0xFFFF
        }
        let minor = parts.count >= 2 ? (Int(parts[1].filter(\.isNumber)) ?? 0) : 0
        let scaled = major * 100 + min(99, max(0, minor))
        return UInt16(max(0, min(Int(UInt16.max - 1), scaled)))
    }

    private static func appendDefinition(local: UInt8, global: UInt16, fields: [FieldDef], to data: inout Data) {
        data.append(0x40 | (local & 0x0F)) // Definition record header
        data.append(0x00)                  // reserved
        data.append(0x00)                  // architecture: 0 = little-endian
        appendUInt16LE(global, to: &data)
        data.append(UInt8(fields.count))
        for field in fields {
            data.append(field.num)
            data.append(field.size)
            data.append(field.baseType)
        }
    }

    private static func appendUInt16LE(_ value: UInt16, to data: inout Data) {
        var le = value.littleEndian
        withUnsafeBytes(of: &le) { data.append(contentsOf: $0) }
    }

    private static func appendInt16LE(_ value: Int16, to data: inout Data) {
        appendUInt16LE(UInt16(bitPattern: value), to: &data)
    }

    private static func appendUInt32LE(_ value: UInt32, to data: inout Data) {
        var le = value.littleEndian
        withUnsafeBytes(of: &le) { data.append(contentsOf: $0) }
    }

    private static func appendInt32LE(_ value: Int32, to data: inout Data) {
        appendUInt32LE(UInt32(bitPattern: value), to: &data)
    }
}
