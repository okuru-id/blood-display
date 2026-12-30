import Foundation

/// Satu sambungan dari laptop. Membaca di utasnya sendiri dan menulis lewat antrean, jadi tidak ada
/// yang menunggu di belakang layar atau dekoder.
final class LaptopConnection {
    var onMessage: ((LaptopConnection, LaptopMessage) -> Void)?
    var onClose: ((LaptopConnection, String) -> Void)?

    let stats = StreamStats()
    /// Sidik sertifikat laptop. Lewat kabel tidak ada: mempercayai laptopnya sudah diminta iPadOS.
    let fingerprint: Data?
    /// Hanya ada di sambungan Wi-Fi.
    let cursorKey: CursorKey?
    /// Hanya disentuh di utas pembaca.
    var features = LaptopFeatures()
    /// Hanya disentuh di utas pembaca, dan sesudah pembacanya selesai.
    var pairing: (attempt: PairingAttempt, name: String)?

    var isWireless: Bool { fingerprint != nil }

    private static let silence = 8
    private static let strangerSilence = 20
    /// Yang belum terpasang hanya boleh mengirim pesan pendek.
    private static let strangerFrame = 4096

    private let transport: Transport
    private let writer = DispatchQueue(label: "ipad-display.tulis", qos: .userInteractive)
    /// Hanya disentuh di antrean `writer`.
    private var open = true
    private var timer: DispatchSourceTimer?

    private let lock = NSLock()
    private var trusted: Bool

    /// Boleh menerima salam, menampilkan layar, dan menerima masukan.
    var isTrusted: Bool { lock.withLock { trusted } }

    init(_ transport: Transport, fingerprint: Data? = nil, trusted: Bool = true) {
        self.transport = transport
        self.fingerprint = fingerprint
        self.trusted = trusted
        cursorKey = fingerprint == nil ? nil : CursorKey()
        transport.patience = trusted ? Self.silence : Self.strangerSilence
    }

    func start(saying first: [String: Any]) {
        send(first)
        if isTrusted { startPinging() } else { giveUpOnStranger() }
        let thread = Thread { self.readLoop() }
        thread.name = "ipad-display.baca"
        thread.qualityOfService = .userInteractive
        thread.start()
    }

    /// Dipanggil di utas pembaca sesudah pemasangan berhasil.
    func trust(saying hello: [String: Any]) {
        let new = lock.withLock { () -> Bool in
            defer { trusted = true }
            return !trusted
        }
        send(hello)
        guard new else { return }
        transport.patience = Self.silence
        startPinging()
    }

    func send(_ message: [String: Any]) {
        let data = Wire.frame(message)
        writer.async { self.write(data) }
    }

    /// Mengirim pesan terakhir, lalu menutup. Kembali sesudah pesannya diserahkan ke sistem.
    func close(saying message: [String: Any]? = nil) {
        writer.sync {
            if let message { write(Wire.frame(message)) }
            if open { transport.finish() }
        }
    }

    private func startPinging() {
        writer.async {
            guard self.open, self.timer == nil else { return }
            let timer = DispatchSource.makeTimerSource(queue: self.writer)
            timer.schedule(deadline: .now(), repeating: 1)
            timer.setEventHandler { [weak self] in
                self?.write(Wire.frame(["type": "ping", "t": (StreamStats.now() * 1000).rounded() / 1000]))
            }
            timer.resume()
            self.timer = timer
        }
    }

    private func giveUpOnStranger() {
        writer.asyncAfter(deadline: .now() + .seconds(Self.strangerSilence)) { [weak self] in
            guard let self, self.open, !self.isTrusted else { return }
            self.transport.finish()
        }
    }

    private func write(_ data: Data) {
        if open { transport.write(data) }
    }

    private func readLoop() {
        var why = ""
        while true {
            guard let head = transport.read(4) else { break }
            let length = head.reduce(0) { $0 << 8 | Int($1) }
            guard length > 0, length <= (isTrusted ? Wire.largestFrame : Self.strangerFrame) else {
                why = String(localized: "data from the laptop cannot be read")
                break
            }
            guard let payload = transport.read(length) else { break }
            autoreleasepool { onMessage?(self, Wire.parse(payload)) }
        }
        if why.isEmpty { why = transport.ending }
        writer.sync {
            open = false
            timer?.cancel()
            timer = nil
            transport.release()
        }
        onClose?(self, why)
    }
}
