import XCTest
@testable import BayRide

final class GPXParserTests: XCTestCase {
    func testParseValidGPXTrackComputesDistanceElevationAndGrade() throws {
        let gpx = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="BayRideTests">
          <trk>
            <name>Test Bay Climb</name>
            <trkseg>
              <trkpt lat="37.8324" lon="-122.4800"><ele>50</ele></trkpt>
              <trkpt lat="37.8324" lon="-122.4850"><ele>80</ele></trkpt>
              <trkpt lat="37.8324" lon="-122.4900"><ele>115</ele></trkpt>
              <trkpt lat="37.8324" lon="-122.4950"><ele>150</ele></trkpt>
            </trkseg>
          </trk>
        </gpx>
        """
        let route = try GPXParser.parse(data: Data(gpx.utf8), surfaceType: .gravel)
        XCTAssertEqual(route.name, "Test Bay Climb")
        XCTAssertTrue(route.isCustom)
        XCTAssertEqual(route.surfaceType, .gravel)
        XCTAssertEqual(route.points.count, 4)
        XCTAssertGreaterThan(route.totalDistanceMeters, 1000)
        XCTAssertGreaterThan(route.totalElevationGainMeters, 50)
        XCTAssertGreaterThan(route.maxGradePercent, 2.0)
        XCTAssertEqual(route.region, "Imported GPX")
    }

    func testParseRoutePointsFallbackNameWhenMissingNameTag() throws {
        let gpx = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1">
          <rte>
            <rtept lat="37.7500" lon="-122.4500"><ele>100</ele></rtept>
            <rtept lat="37.7550" lon="-122.4500"><ele>120</ele></rtept>
          </rte>
        </gpx>
        """
        let route = try GPXParser.parse(data: Data(gpx.utf8), fallbackName: "Twin Peaks Fallback")
        XCTAssertEqual(route.name, "Twin Peaks Fallback")
        XCTAssertEqual(route.points.count, 2)
    }

    func testInvalidXMLAndTooFewPointsThrow() {
        XCTAssertThrowsError(try GPXParser.parse(data: Data("<gpx><trk>".utf8))) { error in
            guard case GPXParserError.invalidXML = error else {
                return XCTFail("Expected invalidXML, got \(error)")
            }
        }

        let singlePoint = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1">
          <trk><trkseg><trkpt lat="37.80" lon="-122.40"><ele>10</ele></trkpt></trkseg></trk>
        </gpx>
        """
        XCTAssertThrowsError(try GPXParser.parse(data: Data(singlePoint.utf8))) { error in
            guard case GPXParserError.tooFewTrackPoints = error else {
                return XCTFail("Expected tooFewTrackPoints, got \(error)")
            }
        }
    }
}
