import Foundation

/// vyshgorod.in.ua and alerts.energy are asked at most once an hour.
/// The stamp is stored on disk so a new process does not ask again.
enum PageGap {
    static let intervalMs: Int64 = 60 * 60 * 1000
    static let vyshgorod = "vyshgorod"

    private static let fileName = "html-page-gap.json"
    private static let lock = NSLock()
    private static var memory: [String: Int64] = [:]

    static func alerts(_ slug: String) -> String { "alerts-page:\(slug)" }

    /// True only when this call is the one that may open the page.
    static func tryAcquire(_ key: String, at now: Int64, directory: URL = AppGroup.cacheDirectory) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        if now - last(key, directory) < intervalMs { return false }
        var stamped = read(directory)
        stamped[key] = now
        memory[token(directory, key)] = now
        write(stamped, directory)
        return true
    }

    private static func last(_ key: String, _ directory: URL) -> Int64 {
        max(memory[token(directory, key)] ?? 0, read(directory)[key] ?? 0)
    }

    private static func token(_ directory: URL, _ key: String) -> String {
        directory.path + "|" + key
    }

    private static func read(_ directory: URL) -> [String: Int64] {
        let file = directory.appendingPathComponent(fileName)
        guard let data = try? Data(contentsOf: file),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return [:] }
        var map: [String: Int64] = [:]
        for (name, value) in json {
            if let number = value as? NSNumber { map[name] = number.int64Value }
        }
        return map
    }

    private static func write(_ values: [String: Int64], _ directory: URL) {
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let numbers = values.mapValues { NSNumber(value: $0) }
        guard let data = try? JSONSerialization.data(withJSONObject: numbers) else { return }
        try? data.write(to: directory.appendingPathComponent(fileName))
    }
}
