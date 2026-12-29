import Foundation

/// Mengubah jari di layar menjadi penunjuk mouse: ketuk untuk klik, geser satu jari untuk menyeret,
/// dan dua jari untuk scroll. Dipakai selama laptop belum menerima multitouch apa adanya.
///
/// Tidak menyentuh UIKit, jadi bisa diuji tanpa iPad.
final class TouchTranslator {
    struct Position: Equatable {
        /// Bagian dari lebar dan tinggi gambar, 0 sampai 1.
        var x: Double
        var y: Double
        /// Letak di layar dalam titik, untuk mengukur jarak.
        var screenX: Double
        var screenY: Double

        func distance(to other: Position) -> Double {
            hypot(screenX - other.screenX, screenY - other.screenY)
        }
    }

    enum Output: Equatable {
        case pointer(phase: String, x: Double, y: Double)
        /// Gerak jari dalam piksel gambar.
        case scroll(dx: Double, dy: Double)
        case scrollEnded
        /// Dua jari mengetuk: klik kanan.
        case secondaryClick(x: Double, y: Double)
    }

    /// Lama menunggu jari kedua sebelum tombol mouse ditekan. Tanpa ini, scroll selalu diawali klik.
    static let patience = 0.07
    /// Jari dianggap diam selama gesernya belum sejauh ini, dalam titik.
    private static let slop = 8.0
    /// Jari yang sudah menekan tidak perlu geser sejauh itu, supaya seret pelan tetap teliti.
    private static let tremor = 3.0
    private static let doubleTapTime = 0.4
    private static let doubleTapDistance = 30.0
    private static let secondaryTapTime = 0.3

    var pictureWidth = 1.0
    var pictureHeight = 1.0

    private enum State {
        case idle
        /// Satu jari turun, dan belum pasti akan jadi apa. `press` adalah titik yang akan diklik, yang
        /// bisa sedikit berbeda dari `touched`, tempat jarinya mendarat.
        case deciding(id: Int, press: Position, touched: Position)
        /// `resting` terisi selama jarinya belum bergerak sejak tombol ditekan.
        case pressing(id: Int, last: Position, resting: Position?)
        case twoFingers(first: Int, second: Int, center: Position, began: Double, scrolled: Bool)
        /// Menunggu semua jari diangkat.
        case finishing
    }

    private var state = State.idle
    private var fingers: [Int: Position] = [:]
    private var lastTap: (at: Position, time: Double)?

    /// Tombol sedang ditunda; panggil `waited` setelah `patience`.
    var isDeciding: Bool {
        if case .deciding = state { return true }
        return false
    }

    func began(_ id: Int, at position: Position, time: Double) -> [Output] {
        fingers[id] = position
        switch state {
        case .idle:
            state = .deciding(id: id, press: snapped(position, time), touched: position)
            return []
        case let .deciding(first, _, _):
            guard let other = fingers[first] else { return [] }
            let center = middle(other, position)
            state = .twoFingers(first: first, second: id, center: center, began: time, scrolled: false)
            // Scroll mengenai jendela di bawah penunjuk, jadi penunjuknya dipindah dulu.
            return [.pointer(phase: "moved", x: center.x, y: center.y)]
        case .pressing, .twoFingers, .finishing:
            return []
        }
    }

    /// Semua jari yang bergerak dalam satu kejadian, supaya scroll dihitung sekali.
    func moved(_ changes: [(id: Int, position: Position)]) -> [Output] {
        for change in changes where fingers[change.id] != nil { fingers[change.id] = change.position }
        switch state {
        case let .deciding(id, press, touched):
            guard let now = fingers[id], now.distance(to: touched) > Self.slop else { return [] }
            state = .pressing(id: id, last: now, resting: nil)
            return [.pointer(phase: "began", x: press.x, y: press.y), .pointer(phase: "moved", x: now.x, y: now.y)]
        case let .pressing(id, last, resting):
            guard let now = fingers[id], now != last else { return [] }
            if let resting, now.distance(to: resting) <= Self.tremor { return [] }
            state = .pressing(id: id, last: now, resting: nil)
            return [.pointer(phase: "moved", x: now.x, y: now.y)]
        case let .twoFingers(first, second, center, began, scrolled):
            guard let a = fingers[first], let b = fingers[second] else { return [] }
            let now = middle(a, b)
            guard scrolled || now.distance(to: center) > Self.slop else { return [] }
            state = .twoFingers(first: first, second: second, center: now, began: began, scrolled: true)
            let dx = (now.x - center.x) * pictureWidth
            let dy = (now.y - center.y) * pictureHeight
            return dx == 0 && dy == 0 ? [] : [.scroll(dx: dx, dy: dy)]
        case .idle, .finishing:
            return []
        }
    }

    func ended(_ id: Int, at position: Position, time: Double) -> [Output] {
        guard fingers[id] != nil else { return [] }
        let before = moved([(id, position)])
        fingers[id] = nil
        var out = before
        switch state {
        case let .deciding(only, press, _) where only == id:
            lastTap = (press, time)
            out += [.pointer(phase: "began", x: press.x, y: press.y), .pointer(phase: "ended", x: press.x, y: press.y)]
            state = .idle
        case let .pressing(only, last, resting) where only == id:
            if resting != nil { lastTap = (last, time) }
            out.append(.pointer(phase: "ended", x: last.x, y: last.y))
            state = .idle
        case let .twoFingers(first, second, center, began, scrolled) where id == first || id == second:
            if scrolled {
                out.append(.scrollEnded)
            } else if time - began < Self.secondaryTapTime {
                out.append(.secondaryClick(x: center.x, y: center.y))
            }
            state = .finishing
        default:
            break
        }
        if fingers.isEmpty { state = .idle }
        return out
    }

    /// iPadOS mengambil alih, misalnya untuk isyarat sistem.
    func cancelled() -> [Output] {
        defer {
            fingers.removeAll()
            state = .idle
        }
        switch state {
        case let .pressing(_, last, _): return [.pointer(phase: "cancelled", x: last.x, y: last.y)]
        case .twoFingers(_, _, _, _, true): return [.scrollEnded]
        default: return []
        }
    }

    /// Jari kedua tidak datang: tombolnya ditekan, jadi tekan lama dan seret pelan tetap jalan.
    func waited() -> [Output] {
        guard case let .deciding(id, press, touched) = state else { return [] }
        state = .pressing(id: id, last: press, resting: touched)
        return [.pointer(phase: "began", x: press.x, y: press.y)]
    }

    /// Ketukan kedua yang meleset sedikit tetap mengenai titik yang sama, supaya jadi klik ganda.
    private func snapped(_ position: Position, _ time: Double) -> Position {
        guard let lastTap, time - lastTap.time < Self.doubleTapTime,
              position.distance(to: lastTap.at) < Self.doubleTapDistance else { return position }
        return lastTap.at
    }

    private func middle(_ a: Position, _ b: Position) -> Position {
        Position(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2,
                 screenX: (a.screenX + b.screenX) / 2, screenY: (a.screenY + b.screenY) / 2)
    }
}
