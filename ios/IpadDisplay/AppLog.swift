import Foundation
import os

/// Catatan yang terlihat di dalam app, ikut muncul di syslog iPad, dan disimpan di berkas supaya
/// masih bisa dibaca sesudah app ditutup atau crash.
@MainActor
final class AppLog: ObservableObject {
    @Published private(set) var lines: [String] = []

    private static let limit = 500
    private static let runningKey = "sedang-terbuka"

    private let system = Logger(subsystem: Bundle.main.bundleIdentifier ?? "ipad-display", category: "app")
    private let clock: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "dd/MM HH:mm:ss.SSS"
        return formatter
    }()
    private let file = URL.applicationSupportDirectory.appending(path: "catatan.txt")
    private let writing = DispatchQueue(label: "ipad-display.catatan", qos: .utility)

    init() {
        try? FileManager.default.createDirectory(at: .applicationSupportDirectory, withIntermediateDirectories: true)
        if let saved = try? String(contentsOf: file, encoding: .utf8) {
            lines = saved.split(separator: "\n").suffix(Self.limit).map(String.init)
            try? (text + "\n").write(to: file, atomically: true, encoding: .utf8)
        }
        let info = Bundle.main.infoDictionary
        let version = "\(info?["CFBundleShortVersionString"] ?? "?") (\(info?["CFBundleVersion"] ?? "?"))"
        add(String(localized: "app opened, version \(version)"))
        if UserDefaults.standard.bool(forKey: Self.runningKey) {
            add(String(localized: "last time the app stopped without notice: it crashed, was reinstalled, or was stopped by iPadOS"))
        }
    }

    /// Dipakai untuk mengenali app yang berhenti mendadak.
    func setRunning(_ running: Bool) {
        UserDefaults.standard.set(running, forKey: Self.runningKey)
    }

    func add(_ text: String) {
        let line = "\(clock.string(from: Date()))  \(text)"
        lines.append(line)
        if lines.count > Self.limit { lines.removeFirst(lines.count - Self.limit) }
        system.notice("\(text, privacy: .public)")
        writing.async { [file] in
            let data = Data((line + "\n").utf8)
            guard let handle = try? FileHandle(forWritingTo: file) else {
                try? data.write(to: file)
                return
            }
            defer { try? handle.close() }
            _ = try? handle.seekToEnd()
            try? handle.write(contentsOf: data)
        }
    }

    var text: String { lines.joined(separator: "\n") }
}
