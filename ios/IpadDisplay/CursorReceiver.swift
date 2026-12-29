import CryptoKit
import Darwin
import Foundation

/// Kunci kursor satu sambungan. Tiap datagram: penghitung 8 byte, lalu isi bersandi ChaCha20-Poly1305.
final class CursorKey {
    let secret = SymmetricKey(size: .bits256)
    private var last: UInt64 = 0
    /// Datagram sah pertama sudah diakui ke laptop.
    private(set) var confirmed = false

    var base64: String { secret.withUnsafeBytes { Data($0).base64EncodedString() } }

    /// `nil` untuk yang tidak bisa dibuka, dan untuk yang tidak lebih baru dari yang terakhir.
    func open(_ datagram: Data) -> (text: Data, first: Bool)? {
        guard datagram.count > 24 else { return nil }
        let head = datagram.prefix(8)
        let count = head.reduce(UInt64(0)) { $0 << 8 | UInt64($1) }
        guard count > last,
              let nonce = try? ChaChaPoly.Nonce(data: Data(count: 4) + head),
              let box = try? ChaChaPoly.SealedBox(nonce: nonce, ciphertext: datagram.dropFirst(8).dropLast(16), tag: datagram.suffix(16)),
              let text = try? ChaChaPoly.open(box, using: secret) else { return nil }
        last = count
        defer { confirmed = true }
        return (text, !confirmed)
    }
}

/// Satu port UDP untuk letak penunjuk mouse. Letak yang hilang tidak dikirim ulang; yang berikutnya
/// lebih berguna.
final class CursorReceiver {
    let port: UInt16
    private let source: DispatchSourceRead

    /// `received` dipanggil di antreannya sendiri.
    init?(received: @escaping (Data) -> Void) {
        let descriptor = socket(AF_INET6, SOCK_DGRAM, 0)
        guard descriptor >= 0 else { return nil }
        var off: Int32 = 0
        setsockopt(descriptor, IPPROTO_IPV6, IPV6_V6ONLY, &off, socklen_t(MemoryLayout<Int32>.size))
        var address = sockaddr_in6()
        address.sin6_len = UInt8(MemoryLayout<sockaddr_in6>.size)
        address.sin6_family = sa_family_t(AF_INET6)
        var size = socklen_t(MemoryLayout<sockaddr_in6>.size)
        let ready = withUnsafeMutablePointer(to: &address) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                bind(descriptor, $0, size) == 0 && getsockname(descriptor, $0, &size) == 0
            }
        }
        guard ready else {
            Darwin.close(descriptor)
            return nil
        }
        _ = fcntl(descriptor, F_SETFL, fcntl(descriptor, F_GETFL) | O_NONBLOCK)
        port = UInt16(bigEndian: address.sin6_port)
        source = DispatchSource.makeReadSource(fileDescriptor: descriptor, queue: DispatchQueue(label: "ipad-display.kursor", qos: .userInteractive))
        source.setEventHandler {
            var buffer = [UInt8](repeating: 0, count: 2048)
            while true {
                let n = recv(descriptor, &buffer, buffer.count, 0)
                guard n > 0 else { return }
                received(Data(buffer[0..<n]))
            }
        }
        source.setCancelHandler { Darwin.close(descriptor) }
        source.resume()
    }

    func stop() { source.cancel() }
}
