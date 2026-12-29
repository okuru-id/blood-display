import Foundation
import os

/// Catatan yang terlihat di dalam app dan ikut muncul di syslog iPad.
@MainActor
final class AppLog: ObservableObject {
    @Published private(set) var lines: [String] = []

    private let system = Logger(subsystem: Bundle.main.bundleIdentifier ?? "ipad-display", category: "app")
    private let clock: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "HH:mm:ss.SSS"
        return formatter
    }()

    func add(_ text: String) {
        lines.append("\(clock.string(from: Date()))  \(text)")
        if lines.count > 500 { lines.removeFirst(lines.count - 500) }
        system.notice("\(text, privacy: .public)")
    }

    var text: String { lines.joined(separator: "\n") }
}
