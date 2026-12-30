import Darwin
import Foundation
import Network
import Security

/// Jalan data ke satu laptop. Pembacaan menunggu di utas pemanggilnya.
protocol Transport: AnyObject {
    /// Kenapa pembacaan terakhir berhenti.
    var ending: String { get }
    /// Lama diam yang masih ditunggu, dalam detik.
    var patience: Int { get set }

    /// `nil` kalau jalannya putus atau terlalu lama diam.
    func read(_ count: Int) -> Data?
    func write(_ data: Data)
    /// Mengirim sisa data lalu menghentikan pembacanya.
    func finish()
    /// Dipanggil sekali, sesudah pembacanya berhenti.
    func release()
}

/// Kabel USB: soket biasa di 127.0.0.1.
final class CableTransport: Transport {
    private(set) var ending = ""
    var patience = 0 {
        didSet {
            var silence = timeval(tv_sec: patience, tv_usec: 0)
            setsockopt(descriptor, SOL_SOCKET, SO_RCVTIMEO, &silence, socklen_t(MemoryLayout<timeval>.size))
        }
    }

    private let descriptor: Int32

    init(descriptor: Int32) {
        self.descriptor = descriptor
        var on: Int32 = 1
        let size = socklen_t(MemoryLayout<Int32>.size)
        setsockopt(descriptor, IPPROTO_TCP, TCP_NODELAY, &on, size)
        setsockopt(descriptor, SOL_SOCKET, SO_NOSIGPIPE, &on, size)
        var stuck = timeval(tv_sec: 3, tv_usec: 0)
        setsockopt(descriptor, SOL_SOCKET, SO_SNDTIMEO, &stuck, socklen_t(MemoryLayout<timeval>.size))
    }

    func write(_ data: Data) {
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

    func finish() { shutdown(descriptor, SHUT_RDWR) }
    func release() { Darwin.close(descriptor) }

    func read(_ count: Int) -> Data? {
        var data = Data(count: count)
        let complete = data.withUnsafeMutableBytes { (raw: UnsafeMutableRawBufferPointer) -> Bool in
            guard let base = raw.baseAddress else { return false }
            var got = 0
            while got < count {
                let n = recv(descriptor, base + got, count - got, 0)
                if n < 0 && errno == EINTR { continue }
                if n == 0 {
                    ending = String(localized: "the laptop closed the connection, or the cable came off")
                    return false
                }
                if n < 0 {
                    let code = errno
                    ending = code == EAGAIN ? String(localized: "the laptop was silent for \(String(patience)) seconds") : String(localized: "the connection broke: \(String(cString: strerror(code)))")
                    return false
                }
                got += n
            }
            return true
        }
        return complete ? data : nil
    }
}

/// Wi-Fi: TLS 1.3 dari Network.framework, yang jabat tangannya sudah selesai.
final class WifiTransport: Transport {
    private(set) var ending = ""
    var patience = 8

    private let connection: NWConnection

    init(_ connection: NWConnection) { self.connection = connection }

    /// Sidik sertifikat lawan. TLS sudah memastikan lawannya memegang kuncinya.
    static func peerFingerprint(_ connection: NWConnection) -> Data? {
        guard let tls = connection.metadata(definition: NWProtocolTLS.definition) as? NWProtocolTLS.Metadata else { return nil }
        var first: Data?
        _ = sec_protocol_metadata_access_peer_certificate_chain(tls.securityProtocolMetadata) { certificate in
            guard first == nil else { return }
            first = SecCertificateCopyData(sec_certificate_copy_ref(certificate).takeRetainedValue()) as Data
        }
        return first.map(PadIdentity.fingerprint)
    }

    func write(_ data: Data) {
        connection.send(content: data, completion: .contentProcessed { [connection] error in
            if error != nil { connection.cancel() }
        })
    }

    func finish() {
        // Tanda selesai dikirim sesudah semua data yang antre.
        let sent = DispatchSemaphore(value: 0)
        connection.send(content: nil, contentContext: .finalMessage, isComplete: true, completion: .contentProcessed { _ in
            sent.signal()
        })
        _ = sent.wait(timeout: .now() + 0.3)
        connection.cancel()
    }

    func release() { connection.cancel() }

    func read(_ count: Int) -> Data? {
        var data = Data()
        data.reserveCapacity(count)
        while data.count < count {
            let wanted = min(count - data.count, 256 * 1024)
            let arrived = DispatchSemaphore(value: 0)
            let box = Box()
            connection.receive(minimumIncompleteLength: wanted, maximumLength: wanted) { part, _, finished, error in
                box.part = part
                box.finished = finished
                box.error = error
                arrived.signal()
            }
            guard arrived.wait(timeout: .now() + .seconds(patience)) == .success else {
                ending = String(localized: "the laptop was silent for \(String(patience)) seconds")
                return nil
            }
            if let part = box.part { data.append(part) }
            if data.count >= count { break }
            if let error = box.error {
                ending = "Wi-Fi putus: \(error.localizedDescription)"
                return nil
            }
            if box.finished || box.part == nil {
                ending = String(localized: "the laptop closed the connection")
                return nil
            }
        }
        return data
    }

    /// Hasil satu penerimaan. Kalau penunggunya sudah menyerah, hasilnya hilang bersama kotaknya.
    private final class Box {
        var part: Data?
        var finished = false
        var error: NWError?
    }
}
