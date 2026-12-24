import Foundation

/// Disk-backed JSON cache for Strava API responses enforcing a strict 7-day TTL.
/// Expired entries are dropped automatically on load and read; `clearAll()` is called on disconnect.
final class StravaSegmentCache {
    static let defaultTTLSeconds: TimeInterval = 7 * 24 * 60 * 60 // 7 days

    private struct CacheEnvelope: Codable {
        let cachedAt: Date
        let payload: Data
    }

    private let fileURL: URL
    private let ttlSeconds: TimeInterval
    private let nowProvider: () -> Date
    private var entries: [String: CacheEnvelope] = [:]
    private let lock = NSLock()

    init(
        directoryURL: URL? = nil,
        ttlSeconds: TimeInterval = StravaSegmentCache.defaultTTLSeconds,
        nowProvider: @escaping () -> Date = Date.init
    ) {
        let baseDir: URL
        if let directoryURL {
            baseDir = directoryURL
        } else {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? FileManager.default.temporaryDirectory
            baseDir = appSupport.appendingPathComponent("BayRide", isDirectory: true)
        }
        try? FileManager.default.createDirectory(at: baseDir, withIntermediateDirectories: true)
        self.fileURL = baseDir.appendingPathComponent("strava_segment_cache.json")
        self.ttlSeconds = ttlSeconds
        self.nowProvider = nowProvider
        loadFromDisk()
    }

    var cachedEntryCount: Int {
        lock.lock()
        defer { lock.unlock() }
        pruneExpiredLocked()
        return entries.count
    }

    var oldestEntryDate: Date? {
        lock.lock()
        defer { lock.unlock() }
        pruneExpiredLocked()
        return entries.values.map(\.cachedAt).min()
    }

    func get<T: Decodable>(_ type: T.Type, forKey key: String) -> T? {
        lock.lock()
        defer { lock.unlock() }
        guard let envelope = entries[key] else { return nil }
        let age = nowProvider().timeIntervalSince(envelope.cachedAt)
        if age >= ttlSeconds || age < -60 {
            entries.removeValue(forKey: key)
            persistLocked()
            return nil
        }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return try? decoder.decode(type, from: envelope.payload)
    }

    func set<T: Encodable>(_ value: T, forKey key: String) {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        guard let data = try? encoder.encode(value) else { return }

        lock.lock()
        defer { lock.unlock() }
        pruneExpiredLocked()
        entries[key] = CacheEnvelope(cachedAt: nowProvider(), payload: data)
        persistLocked()
    }

    func remove(forKey key: String) {
        lock.lock()
        defer { lock.unlock() }
        if entries.removeValue(forKey: key) != nil {
            persistLocked()
        }
    }

    func pruneExpired() {
        lock.lock()
        defer { lock.unlock() }
        if pruneExpiredLocked() {
            persistLocked()
        }
    }

    func clearAll() {
        lock.lock()
        defer { lock.unlock() }
        entries.removeAll()
        try? FileManager.default.removeItem(at: fileURL)
    }

    // MARK: - Disk Persistence

    private func loadFromDisk() {
        lock.lock()
        defer { lock.unlock() }
        guard let data = try? Data(contentsOf: fileURL) else { return }
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        guard let loaded = try? decoder.decode([String: CacheEnvelope].self, from: data) else {
            entries.removeAll()
            return
        }
        entries = loaded
        if pruneExpiredLocked() {
            persistLocked()
        }
    }

    @discardableResult
    private func pruneExpiredLocked() -> Bool {
        let now = nowProvider()
        let beforeCount = entries.count
        entries = entries.filter { _, envelope in
            let age = now.timeIntervalSince(envelope.cachedAt)
            return age < ttlSeconds && age >= -60
        }
        return entries.count != beforeCount
    }

    private func persistLocked() {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .iso8601
        if let data = try? encoder.encode(entries) {
            try? data.write(to: fileURL, options: .atomic)
        }
    }
}
