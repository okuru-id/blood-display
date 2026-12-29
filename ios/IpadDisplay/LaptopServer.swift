import CoreVideo
import Darwin
import Foundation

/// Menunggu laptop di port yang dicari pengirim Linux, dan memutar sambungan yang mengirim gambar.
///
/// Hanya mendengarkan di 127.0.0.1. Kabel USB sampai ke app lewat alamat itu, sedangkan perangkat
/// lain di Wi-Fi tidak bisa.
final class LaptopServer {
    struct Panel: Equatable {
        var width = 0
        var height = 0
        var scale = 2.0
        var maximumRate = 60
    }

    enum Event {
        case listening
        case cannotListen(String)
        case playing(width: Int, height: Int, features: LaptopFeatures)
        case stopped(String)
        case note(String)
        case report(StreamStats.Report)
    }

    /// Dipanggil di antrean utama.
    var onEvent: ((Event) -> Void)?
    /// Dipanggil dari antrean dekode.
    var onPicture: ((CVPixelBuffer) -> Void)?
    /// Dipanggil dari utas pembaca.
    var onCursor: ((CursorSpot) -> Void)?
    var onCursorPicture: ((CursorPicture) -> Void)?

    /// Semua keadaan di bawah ini hanya disentuh di antrean ini.
    private let queue = DispatchQueue(label: "ipad-display.sambungan", qos: .userInteractive)
    private var wanted = false
    private var listener: DispatchSourceRead?
    private var retry: DispatchWorkItem?
    private var panel = Panel()
    private var connections: [ObjectIdentifier: LaptopConnection] = [:]
    private var reporter: DispatchSourceTimer?

    /// Sambungan yang gambarnya sedang diputar, dibaca dari utas pembaca.
    private let lock = NSLock()
    private var active: LaptopConnection?
    /// Yang menerima sentuhan. Baru berganti sesudah sentuhan lama dilepas, jadi laptop yang baru
    /// menyambung tidak menerima sisa gerak jari yang turunnya tidak pernah dilihatnya.
    private var inputTarget: LaptopConnection?

    private let decoding = DispatchQueue(label: "ipad-display.dekode", qos: .userInteractive)
    /// Keduanya hanya disentuh di antrean `decoding`.
    private let decoder = VideoDecoder()
    private var askedForKeyAt = 0.0

    func start(_ panel: Panel) {
        queue.async {
            self.panel = panel
            self.wanted = true
            if self.listener == nil { self.listen() }
        }
    }

    /// Ukuran layar berubah, misalnya karena iPad diputar. Laptop menyesuaikan gambarnya.
    func update(_ panel: Panel) {
        queue.async {
            guard panel != self.panel else { return }
            self.panel = panel
            for connection in self.connections.values { connection.send(self.hello()) }
        }
    }

    /// Berhenti sebelum iPadOS membekukan app. Laptop diberi tahu, jadi tidak menunggu.
    func stop(_ reason: String) {
        queue.sync {
            wanted = false
            retry?.cancel()
            listener?.cancel()
            listener = nil
            for connection in connections.values { connection.close(saying: ["type": reason]) }
        }
    }

    func sendInput(_ message: [String: Any]) {
        lock.withLock { inputTarget }?.send(message)
    }

    /// Mulai sekarang sentuhan dikirim ke laptop yang layarnya sedang tampil.
    func directInputToActive() {
        lock.withLock { inputTarget = active }
    }

    private func hello() -> [String: Any] {
        let size: [String: Any] = ["pixelsWide": panel.width, "pixelsHigh": panel.height, "scale": panel.scale]
        return [
            "type": "hello", "pv": 3, "device": "iPad",
            "pixelsWide": panel.width, "pixelsHigh": panel.height, "scale": panel.scale,
            "displayMaxFrameRate": panel.maximumRate,
            "panel": size,
            "videoCaps": [["codec": "h264", "maxFrameRate": panel.maximumRate]],
        ]
    }

    private func listen() {
        guard wanted else { return }
        let descriptor = socket(AF_INET, SOCK_STREAM, 0)
        guard descriptor >= 0 else { return listenLater("socket: \(Self.lastError())") }
        var on: Int32 = 1
        setsockopt(descriptor, SOL_SOCKET, SO_REUSEADDR, &on, socklen_t(MemoryLayout<Int32>.size))
        var address = sockaddr_in()
        address.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        address.sin_family = sa_family_t(AF_INET)
        address.sin_port = Wire.port.bigEndian
        address.sin_addr.s_addr = inet_addr("127.0.0.1")
        let bound = withUnsafePointer(to: &address) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                bind(descriptor, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        guard bound == 0, Darwin.listen(descriptor, 8) == 0 else {
            let why = errno == EADDRINUSE ? "Port \(Wire.port) sedang dipakai app lain. Tutup OpenDisplay di iPad." : Self.lastError()
            Darwin.close(descriptor)
            return listenLater(why)
        }
        _ = fcntl(descriptor, F_SETFL, fcntl(descriptor, F_GETFL) | O_NONBLOCK)
        let source = DispatchSource.makeReadSource(fileDescriptor: descriptor, queue: queue)
        source.setEventHandler { [weak self] in self?.accept(descriptor) }
        source.setCancelHandler { Darwin.close(descriptor) }
        source.resume()
        listener = source
        tell(.listening)
    }

    private func listenLater(_ why: String) {
        tell(.cannotListen(why))
        let again = DispatchWorkItem { [weak self] in self?.listen() }
        retry = again
        queue.asyncAfter(deadline: .now() + 2, execute: again)
    }

    private func accept(_ listening: Int32) {
        while true {
            let descriptor = Darwin.accept(listening, nil, nil)
            guard descriptor >= 0 else { return }
            // Soket baru mewarisi sifat tidak menunggu, padahal pembacanya memang harus menunggu.
            _ = fcntl(descriptor, F_SETFL, fcntl(descriptor, F_GETFL) & ~O_NONBLOCK)
            let connection = LaptopConnection(descriptor: descriptor)
            connection.onMessage = { [weak self] in self?.received($1, from: $0) }
            connection.onClose = { [weak self] in self?.closed($0, $1) }
            connections[ObjectIdentifier(connection)] = connection
            connection.start(hello: hello())
        }
    }

    private func isActive(_ connection: LaptopConnection) -> Bool {
        lock.withLock { active === connection }
    }

    /// Berjalan di utas pembaca milik sambungannya.
    private func received(_ message: LaptopMessage, from connection: LaptopConnection) {
        switch message {
        case let .welcome(features):
            connection.features = LaptopFeatures(features)
        case let .streamConfig(codec, width, height):
            takeOver(connection, codec, width, height)
        case let .video(data, capturedAt):
            guard isActive(connection) else { return }
            decoding.async { self.play(data, capturedAt, connection) }
        case let .cursor(spot):
            if isActive(connection) { onCursor?(spot) }
        case let .cursorPicture(picture):
            if isActive(connection) { onCursorPicture?(picture) }
        case let .pong(sent, laptop):
            connection.stats.pong(sent: sent, laptop: laptop)
        case .other:
            // Protokolnya meminta pesan yang tidak dikenal diabaikan.
            break
        }
    }

    /// Yang mengumumkan video menjadi pemilik layar. Sambungan yang hanya bertanya tidak mengganggu.
    private func takeOver(_ connection: LaptopConnection, _ codec: String, _ width: Int, _ height: Int) {
        let previous = lock.withLock { () -> LaptopConnection? in
            let before = active
            active = connection
            return before
        }
        if let previous, previous !== connection { previous.close() }
        decoding.async {
            self.decoder.reset()
            self.askedForKeyAt = 0
        }
        _ = connection.stats.take()
        let features = connection.features
        queue.async {
            self.startReporting(connection)
            self.tell(.playing(width: width, height: height, features: features))
            if codec != "h264" { self.tell(.note("laptop mengirim \(codec), yang belum didukung")) }
        }
    }

    private func play(_ data: Data, _ capturedAt: Double?, _ connection: LaptopConnection) {
        guard isActive(connection) else { return }
        let began = StreamStats.now()
        switch decoder.decode(data) {
        case let .picture(picture):
            onPicture?(picture)
            connection.stats.decoded(bytes: data.count, capturedAt: capturedAt, milliseconds: StreamStats.now() - began)
        case let .needsKeyFrame(why):
            // Satu permintaan cukup; diulang kalau jawabannya tidak datang.
            guard began - askedForKeyAt > 500 else { return }
            askedForKeyAt = began
            connection.send(["type": "kf"])
            tell(.note("minta gambar kunci: \(why)"))
        case .nothing:
            break
        }
    }

    private func startReporting(_ connection: LaptopConnection) {
        reporter?.cancel()
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now() + 2, repeating: 2)
        timer.setEventHandler { [weak self, weak connection] in
            guard let self, let connection else { return }
            let report = connection.stats.take()
            var message: [String: Any] = ["type": "stats", "transport": "usb"]
            message["fps"] = Self.rounded(report.fps)
            message["mbps"] = Self.rounded(report.mbps)
            if let value = report.delay50 { message["e2e50"] = Self.rounded(value) }
            if let value = report.delay95 { message["e2e95"] = Self.rounded(value) }
            if let value = report.decode50 { message["dec50"] = Self.rounded(value) }
            if let value = report.roundTrip { message["rtt"] = Self.rounded(value) }
            connection.send(message)
            self.tell(.report(report))
        }
        timer.resume()
        reporter = timer
    }

    private func closed(_ connection: LaptopConnection, _ why: String) {
        let wasActive = lock.withLock { () -> Bool in
            if inputTarget === connection { inputTarget = nil }
            guard active === connection else { return false }
            active = nil
            return true
        }
        queue.async {
            self.connections[ObjectIdentifier(connection)] = nil
            guard wasActive else { return }
            self.reporter?.cancel()
            self.reporter = nil
            self.tell(.stopped(why))
        }
    }

    private func tell(_ event: Event) {
        DispatchQueue.main.async { self.onEvent?(event) }
    }

    private static func rounded(_ value: Double) -> Double { (value * 10).rounded() / 10 }
    private static func lastError() -> String { String(cString: strerror(errno)) }
}
