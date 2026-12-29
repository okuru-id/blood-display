import Darwin
import Foundation

/// Satu sambungan dari laptop. Membaca di utasnya sendiri dan menulis lewat antrean, jadi tidak ada
/// yang menunggu di belakang layar atau dekoder.
final class LaptopConnection {
    var onMessage: ((LaptopConnection, LaptopMessage) -> Void)?
    var onClose: ((LaptopConnection, String) -> Void)?

    let stats = StreamStats()
    /// Hanya disentuh di utas pembaca.
    var features = LaptopFeatures()

    private let descriptor: Int32
    private let writer = DispatchQueue(label: "ipad-display.tulis", qos: .userInteractive)
    /// Hanya disentuh di antrean `writer`.
    private var open = true
    private var timer: DispatchSourceTimer?
    /// Kenapa pembacaan berhenti. Hanya disentuh di utas pembaca.
    private var ending = ""

    init(descriptor: Int32) {
        self.descriptor = descriptor
        var on: Int32 = 1
        let size = socklen_t(MemoryLayout<Int32>.size)
        setsockopt(descriptor, IPPROTO_TCP, TCP_NODELAY, &on, size)
        setsockopt(descriptor, SOL_SOCKET, SO_NOSIGPIPE, &on, size)
        // Laptop mengirim ping tiap 2 detik; diam lebih lama dari ini berarti kabelnya dicabut.
        var silence = timeval(tv_sec: 8, tv_usec: 0)
        setsockopt(descriptor, SOL_SOCKET, SO_RCVTIMEO, &silence, socklen_t(MemoryLayout<timeval>.size))
        var stuck = timeval(tv_sec: 3, tv_usec: 0)
        setsockopt(descriptor, SOL_SOCKET, SO_SNDTIMEO, &stuck, socklen_t(MemoryLayout<timeval>.size))
    }

    func start(hello: [String: Any]) {
        send(hello)
        let timer = DispatchSource.makeTimerSource(queue: writer)
        timer.schedule(deadline: .now(), repeating: 1)
        timer.setEventHandler { [weak self] in
            self?.write(Wire.frame(["type": "ping", "t": (StreamStats.now() * 1000).rounded() / 1000]))
        }
        timer.resume()
        self.timer = timer
        let thread = Thread { self.readLoop() }
        thread.name = "ipad-display.baca"
        thread.qualityOfService = .userInteractive
        thread.start()
    }

    func send(_ message: [String: Any]) {
        let data = Wire.frame(message)
        writer.async { self.write(data) }
    }

    /// Mengirim pesan terakhir, lalu menutup. Kembali sesudah pesannya diserahkan ke sistem.
    func close(saying message: [String: Any]? = nil) {
        writer.sync {
            if let message { write(Wire.frame(message)) }
            if open { shutdown(descriptor, SHUT_RDWR) }
        }
    }

    private func write(_ data: Data) {
        guard open else { return }
        data.withUnsafeBytes { (raw: UnsafeRawBufferPointer) in
            guard let base = raw.baseAddress else { return }
            var done = 0
            while done < raw.count {
                let n = Darwin.send(descriptor, base + done, raw.count - done, 0)
                if n < 0 && errno == EINTR { continue }
                if n <= 0 {
                    // Pembacanya yang menutup dan memberi tahu.
                    shutdown(descriptor, SHUT_RDWR)
                    return
                }
                done += n
            }
        }
    }

    private func readLoop() {
        var why = ""
        while true {
            guard let head = read(4) else { break }
            let length = head.reduce(0) { $0 << 8 | Int($1) }
            guard length > 0, length <= Wire.largestFrame else {
                why = "data dari laptop tidak bisa dibaca"
                break
            }
            guard let payload = read(length) else { break }
            autoreleasepool { onMessage?(self, Wire.parse(payload)) }
        }
        if why.isEmpty { why = ending }
        writer.sync {
            open = false
            timer?.cancel()
            timer = nil
            Darwin.close(descriptor)
        }
        onClose?(self, why)
    }

    private func read(_ count: Int) -> Data? {
        var data = Data(count: count)
        let complete = data.withUnsafeMutableBytes { (raw: UnsafeMutableRawBufferPointer) -> Bool in
            guard let base = raw.baseAddress else { return false }
            var got = 0
            while got < count {
                let n = recv(descriptor, base + got, count - got, 0)
                if n < 0 && errno == EINTR { continue }
                if n == 0 {
                    ending = "laptop menutup sambungan, atau kabelnya terlepas"
                    return false
                }
                if n < 0 {
                    let code = errno
                    ending = code == EAGAIN ? "laptop diam selama 8 detik" : "sambungan rusak: \(String(cString: strerror(code)))"
                    return false
                }
                got += n
            }
            return true
        }
        return complete ? data : nil
    }
}
