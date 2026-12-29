import CryptoKit
import Foundation

/// Satu percobaan pemasangan dengan kode 6 angka, sisi iPad.
///
/// Skemanya Passkey Entry dari Bluetooth LE Secure Connections, dengan sidik kedua sertifikat TLS
/// sebagai yang diikat. Uraian dan contoh angkanya ada di protokol Wi-Fi.
final class PairingAttempt {
    enum Step: Equatable {
        case reply([String: String], round: Int)
        case succeeded
        case failed(String)
    }

    private static let rounds = 20
    private static let laptop = UInt8(ascii: "L")
    private static let pad = UInt8(ascii: "P")

    private let code: Int
    private let laptopPrint: Data
    private let padPrint: Data
    private var round = 0
    private var theirs: Data?
    private var nonce = Data()
    /// Sekali gagal, tidak ada langkah lain yang diterima.
    private var failed = false

    init(code: Int, laptopPrint: Data, padPrint: Data) {
        self.code = code
        self.laptopPrint = laptopPrint
        self.padPrint = padPrint
    }

    static func promise(_ role: UInt8, _ round: Int, bit: Int, _ laptop: Data, _ pad: Data, _ nonce: Data) -> Data {
        var hash = SHA256()
        hash.update(data: Data("ipad-display pair 1".utf8))
        hash.update(data: Data([0, role, UInt8(round), UInt8(bit)]))
        hash.update(data: laptop)
        hash.update(data: pad)
        hash.update(data: nonce)
        return Data(hash.finalize())
    }

    func step(_ kind: String, round given: Int?, value: Data?) -> Step {
        guard !failed else { return .failed("order") }
        let result = next(kind, given, value)
        if case .failed = result { failed = true }
        return result
    }

    private func next(_ kind: String, _ given: Int?, _ value: Data?) -> Step {
        let bit = (code >> round) & 1
        switch kind {
        case "pairCommit":
            guard round < Self.rounds, given == round, theirs == nil, let value, value.count == 32 else { return .failed("order") }
            theirs = value
            nonce = Data(SymmetricKey(size: .bits256).withUnsafeBytes { Array($0) })
            let mine = Self.promise(Self.pad, round, bit: bit, laptopPrint, padPrint, nonce)
            return .reply(["type": "pairCommit", "c": mine.hex], round: round)
        case "pairOpen":
            guard given == round, let promised = theirs, let value, value.count == 32 else { return .failed("order") }
            let expected = Self.promise(Self.laptop, round, bit: bit, laptopPrint, padPrint, value)
            guard Self.same(expected, promised) else { return .failed("code") }
            let answer = Step.reply(["type": "pairOpen", "n": nonce.hex], round: round)
            theirs = nil
            round += 1
            return answer
        case "pairDone":
            return round == Self.rounds ? .succeeded : .failed("order")
        default:
            return .failed("order")
        }
    }

    /// Lamanya tidak bergantung pada letak bedanya.
    private static func same(_ a: Data, _ b: Data) -> Bool {
        a.count == b.count && zip(a, b).reduce(UInt8(0)) { $0 | ($1.0 ^ $1.1) } == 0
    }
}

/// Halaman pemasangan: terbuka sebentar, satu kode untuk satu percobaan, dan tutup sesudah
/// beberapa kali gagal. Dipakai dari antrean utama dan utas pembaca.
final class PairingDesk {
    /// Dipanggil dari utas mana saja: kode yang harus tampil, atau `nil` kalau halamannya tutup.
    var onChange: ((String?) -> Void)?

    private static let openFor = 180.0
    private static let attempts = 5

    private let lock = NSLock()
    private var code: Int?
    private var until = 0.0
    private var left = 0
    private var busy = false

    var isOpen: Bool { lock.withLock { openNow } }

    /// Dipanggil dengan `lock` terpegang.
    private var openNow: Bool { code != nil && ProcessInfo.processInfo.systemUptime < until }

    func open() {
        change {
            code = fresh()
            until = ProcessInfo.processInfo.systemUptime + Self.openFor
            left = Self.attempts
        }
    }

    func close() {
        change { code = nil }
    }

    /// Menutup kalau waktunya habis.
    func tick() {
        guard lock.withLock({ code != nil && !openNow }) else { return }
        close()
    }

    /// Mengambil kode untuk satu percobaan. Kode itu langsung diganti di layar.
    func begin() -> Int? {
        var taken: Int?
        change {
            guard openNow, !busy, left > 0 else { return }
            taken = code
            busy = true
            left -= 1
            code = fresh()
        }
        return taken
    }

    func ended(succeeded: Bool) {
        change {
            busy = false
            if succeeded || left == 0 { code = nil }
        }
    }

    /// Untuk uji di simulator, yang tidak bisa membaca kodenya dari layar.
    var fixedCode: Int?

    private func fresh() -> Int { fixedCode ?? Int.random(in: 0...999_999) }

    private func change(_ body: () -> Void) {
        let shown = lock.withLock { () -> String? in
            body()
            return code.map { String(format: "%06d", $0) }
        }
        onChange?(shown)
    }
}

/// Laptop yang boleh menyambung lewat Wi-Fi, dikenali dari sidik sertifikatnya.
final class PairedLaptops {
    struct Laptop: Codable, Identifiable, Equatable {
        var print: Data
        var name: String
        var since: Date
        var id: Data { print }
    }

    /// Dipanggil dari utas mana saja.
    var onChange: (([Laptop]) -> Void)?

    private let lock = NSLock()
    private var list: [Laptop]
    private let key = "laptop-terpasang"

    init() {
        list = UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode([Laptop].self, from: $0) } ?? []
    }

    var all: [Laptop] { lock.withLock { list } }

    func contains(_ print: Data) -> Bool { lock.withLock { list.contains { $0.print == print } } }
    func name(_ print: Data) -> String? { lock.withLock { list.first { $0.print == print }?.name } }

    func add(_ print: Data, name: String) {
        change {
            list.removeAll { $0.print == print }
            list.append(Laptop(print: print, name: name, since: Date()))
        }
    }

    func remove(_ print: Data) {
        change { list.removeAll { $0.print == print } }
    }

    private func change(_ body: () -> Void) {
        let now = lock.withLock { () -> [Laptop] in
            body()
            UserDefaults.standard.set(try? JSONEncoder().encode(list), forKey: key)
            return list
        }
        onChange?(now)
    }
}

extension Data {
    var hex: String { map { String(format: "%02x", $0) }.joined() }

    init?(hex: String) {
        let digits = Array(hex.utf8)
        guard digits.count % 2 == 0 else { return nil }
        var bytes = [UInt8]()
        for at in stride(from: 0, to: digits.count, by: 2) {
            guard let high = Self.digit(digits[at]), let low = Self.digit(digits[at + 1]) else { return nil }
            bytes.append(high << 4 | low)
        }
        self.init(bytes)
    }

    private static func digit(_ c: UInt8) -> UInt8? {
        switch c {
        case 0x30...0x39: return c - 0x30
        case 0x61...0x66: return c - 0x61 + 10
        default: return nil
        }
    }
}
