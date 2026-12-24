import Foundation

@MainActor
final class RideHistoryStore: ObservableObject {
    @Published private(set) var rides: [RideRecord] = []
    @Published private(set) var customRoutes: [TrailRoute] = []

    private let baseURL: URL
    private let ridesURL: URL
    private let customRoutesURL: URL
    private let fitDirURL: URL

    init() {
        let fm = FileManager.default
        let appSupport = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? fm.temporaryDirectory
        baseURL = appSupport.appendingPathComponent("BayRide", isDirectory: true)
        ridesURL = baseURL.appendingPathComponent("rides.json")
        customRoutesURL = baseURL.appendingPathComponent("custom_routes.json")
        fitDirURL = baseURL.appendingPathComponent("FIT", isDirectory: true)

        try? fm.createDirectory(at: fitDirURL, withIntermediateDirectories: true)
        load()
    }

    func load() {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        if let data = try? Data(contentsOf: ridesURL),
           let loaded = try? decoder.decode([RideRecord].self, from: data) {
            rides = loaded.sorted { $0.startDate > $1.startDate }
        }
        if let data = try? Data(contentsOf: customRoutesURL),
           let loaded = try? decoder.decode([TrailRoute].self, from: data) {
            customRoutes = loaded
        }
    }

    func saveRide(_ ride: RideRecord) -> (record: RideRecord, fitData: Data) {
        let fitData = FITFileEncoder.encode(ride: ride)
        let fitName = "bayride-\(ride.id.uuidString).fit"
        let fitURL = fitDirURL.appendingPathComponent(fitName)
        try? fitData.write(to: fitURL, options: .atomic)

        var stored = ride
        stored.fitFileName = fitName
        if let idx = rides.firstIndex(where: { $0.id == stored.id }) {
            rides[idx] = stored
        } else {
            rides.insert(stored, at: 0)
        }
        persistRides()
        return (stored, fitData)
    }

    func updateRide(_ ride: RideRecord) {
        if let idx = rides.firstIndex(where: { $0.id == ride.id }) {
            rides[idx] = ride
            persistRides()
        }
    }

    func deleteRide(id: UUID) {
        if let idx = rides.firstIndex(where: { $0.id == id }) {
            if let fileName = rides[idx].fitFileName {
                try? FileManager.default.removeItem(at: fitDirURL.appendingPathComponent(fileName))
            }
            rides.remove(at: idx)
            persistRides()
        }
    }

    func fitFileURL(for ride: RideRecord) -> URL? {
        if let fileName = ride.fitFileName {
            let url = fitDirURL.appendingPathComponent(fileName)
            if FileManager.default.fileExists(atPath: url.path) {
                return url
            }
        }
        let fitData = FITFileEncoder.encode(ride: ride)
        let fileName = "bayride-\(ride.id.uuidString).fit"
        let url = fitDirURL.appendingPathComponent(fileName)
        do {
            try fitData.write(to: url, options: .atomic)
            var updated = ride
            updated.fitFileName = fileName
            updateRide(updated)
            return url
        } catch {
            return nil
        }
    }

    func fitData(for ride: RideRecord) -> Data {
        if let url = fitFileURL(for: ride), let data = try? Data(contentsOf: url) {
            return data
        }
        return FITFileEncoder.encode(ride: ride)
    }

    func addCustomRoute(_ route: TrailRoute) {
        customRoutes.insert(route, at: 0)
        persistCustomRoutes()
    }

    func deleteCustomRoute(id: String) {
        customRoutes.removeAll { $0.id == id }
        persistCustomRoutes()
    }

    private func persistRides() {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        if let data = try? encoder.encode(rides) {
            try? data.write(to: ridesURL, options: .atomic)
        }
    }

    private func persistCustomRoutes() {
        if let data = try? JSONEncoder().encode(customRoutes) {
            try? data.write(to: customRoutesURL, options: .atomic)
        }
    }
}
