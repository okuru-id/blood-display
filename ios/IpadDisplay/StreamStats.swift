import Foundation

/// Angka satu sambungan: gambar per detik, jeda, dan lama dekode. Aman dipakai dari beberapa antrean.
final class StreamStats {
    struct Report {
        var fps = 0.0
        var mbps = 0.0
        /// Dari gambar diambil di laptop sampai selesai didekode di iPad, ms.
        var delay50: Double?
        var delay95: Double?
        var decode50: Double?
        var roundTrip: Double?
    }

    private let lock = NSLock()
    private var since = Date()
    private var pictures = 0
    private var bytes = 0
    private var delays: [Double] = []
    private var decodes: [Double] = []
    /// Selisih jam laptop dan iPad dari ping terakhir, bersama lama bolak-baliknya.
    private var clocks: [(roundTrip: Double, offset: Double)] = []

    static func now() -> Double { Date().timeIntervalSince1970 * 1000 }

    func pong(sent: Double, laptop: Double) {
        let received = Self.now()
        let trip = received - sent
        guard trip >= 0, trip < 5000 else { return }
        lock.withLock {
            clocks.append((trip, laptop - (sent + received) / 2))
            if clocks.count > 10 { clocks.removeFirst() }
        }
    }

    func decoded(bytes size: Int, capturedAt: Double?, milliseconds: Double) {
        let now = Self.now()
        lock.withLock {
            pictures += 1
            bytes += size
            decodes.append(milliseconds)
            // Ping yang paling cepat kembali paling tahu selisih jamnya.
            if let capturedAt, let best = clocks.min(by: { $0.roundTrip < $1.roundTrip }) {
                delays.append(now + best.offset - capturedAt)
            }
        }
    }

    /// Angka sejak laporan sebelumnya.
    func take() -> Report {
        lock.withLock {
            let seconds = max(Date().timeIntervalSince(since), 0.001)
            var report = Report()
            report.fps = Double(pictures) / seconds
            report.mbps = Double(bytes) * 8 / 1_000_000 / seconds
            report.delay50 = Self.percentile(delays, 0.5)
            report.delay95 = Self.percentile(delays, 0.95)
            report.decode50 = Self.percentile(decodes, 0.5)
            report.roundTrip = clocks.map(\.roundTrip).min()
            since = Date()
            pictures = 0
            bytes = 0
            delays.removeAll(keepingCapacity: true)
            decodes.removeAll(keepingCapacity: true)
            return report
        }
    }

    private static func percentile(_ values: [Double], _ share: Double) -> Double? {
        guard !values.isEmpty else { return nil }
        let sorted = values.sorted()
        return sorted[Int(Double(sorted.count - 1) * share)]
    }
}
