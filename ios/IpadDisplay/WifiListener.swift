import Foundation
import Network
import Security

/// Mengiklankan iPad di jaringan dan menerima sambungan TLS dari laptop. Siapa lawannya dan boleh apa,
/// diputuskan `LaptopServer`.
final class WifiListener {
    static let service = "_ipaddisplay._tcp"
    static let usualPort: UInt16 = 9001
    /// Lebih banyak jabat tangan sekaligus dari ini berarti ada yang membanjiri.
    private static let handshakesAtOnce = 8

    enum Event {
        case ready(port: UInt16)
        case trouble(String)
    }

    /// Semuanya dipanggil di antrean yang diberikan ke `init`.
    var onEvent: ((Event) -> Void)?
    var onConnection: ((NWConnection, Data) -> Void)?

    private static let checking = DispatchQueue(label: "ipad-display.sertifikat")
    private let queue: DispatchQueue
    private let identity: PadIdentity
    private let id: String
    private var listener: NWListener?
    private var handshakes: [ObjectIdentifier: NWConnection] = [:]
    private var retry: DispatchWorkItem?

    init(queue: DispatchQueue, identity: PadIdentity, id: String) {
        self.queue = queue
        self.identity = identity
        self.id = id
    }

    func start() { listen(on: NWEndpoint.Port(rawValue: Self.usualPort) ?? .any) }

    func stop() {
        retry?.cancel()
        listener?.stateUpdateHandler = nil
        listener?.newConnectionHandler = nil
        listener?.cancel()
        listener = nil
        for connection in handshakes.values { connection.cancel() }
        handshakes = [:]
    }

    private func parameters() -> NWParameters? {
        guard let local = sec_identity_create(identity.identity) else { return nil }
        let tls = NWProtocolTLS.Options()
        let options = tls.securityProtocolOptions
        sec_protocol_options_set_min_tls_protocol_version(options, .TLSv13)
        sec_protocol_options_set_max_tls_protocol_version(options, .TLSv13)
        sec_protocol_options_set_local_identity(options, local)
        sec_protocol_options_set_tls_resumption_enabled(options, false)
        sec_protocol_options_set_tls_tickets_enabled(options, false)
        sec_protocol_options_set_peer_authentication_required(options, true)
        // Sertifikatnya ditandatangani sendiri. Sidiknya diperiksa sesudah jabat tangan, karena laptop
        // yang belum terpasang masih harus bisa memulai pemasangan.
        sec_protocol_options_set_verify_block(options, { _, _, complete in complete(true) }, Self.checking)
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        let parameters = NWParameters(tls: tls, tcp: tcp)
        parameters.allowLocalEndpointReuse = true
        parameters.prohibitedInterfaceTypes = [.cellular]
        parameters.serviceClass = .interactiveVideo
        return parameters
    }

    private func listen(on port: NWEndpoint.Port) {
        guard let parameters = parameters(), let listener = try? NWListener(using: parameters, on: port) else {
            onEvent?(.trouble(String(localized: "Wi-Fi could not be opened.")))
            return
        }
        listener.service = NWListener.Service(type: Self.service, txtRecord: NWTXTRecord(["v": "1", "id": id]))
        listener.newConnectionHandler = { [weak self] in self?.greet($0) }
        listener.stateUpdateHandler = { [weak self, weak listener] state in
            guard let self, let listener, self.listener === listener else { return }
            switch state {
            case .ready:
                self.onEvent?(.ready(port: listener.port?.rawValue ?? 0))
            case let .waiting(error):
                self.onEvent?(.trouble(Self.explain(error)))
            case let .failed(error):
                listener.cancel()
                self.listener = nil
                if case .posix(.EADDRINUSE) = error, port != .any { return self.listen(on: .any) }
                self.onEvent?(.trouble(Self.explain(error)))
                let again = DispatchWorkItem { [weak self] in self?.start() }
                self.retry = again
                self.queue.asyncAfter(deadline: .now() + 3, execute: again)
            default:
                break
            }
        }
        self.listener = listener
        listener.start(queue: queue)
    }

    private func greet(_ connection: NWConnection) {
        guard handshakes.count < Self.handshakesAtOnce else { return connection.cancel() }
        let key = ObjectIdentifier(connection)
        handshakes[key] = connection
        connection.stateUpdateHandler = { [weak self, weak connection] state in
            self?.queue.async {
                guard let self, let connection else { return }
                switch state {
                case .ready:
                    guard self.handshakes.removeValue(forKey: key) != nil else { return }
                    connection.stateUpdateHandler = nil
                    guard let print = WifiTransport.peerFingerprint(connection) else { return connection.cancel() }
                    self.onConnection?(connection, print)
                case .failed, .cancelled:
                    self.handshakes[key] = nil
                    connection.cancel()
                default:
                    break
                }
            }
        }
        // Antreannya sendiri: yang menunggu datanya tidak boleh menahan antrean pemilik.
        connection.start(queue: DispatchQueue(label: "ipad-display.wifi", qos: .userInteractive))
        queue.asyncAfter(deadline: .now() + 10) { [weak self, weak connection] in
            guard let self, let connection, self.handshakes[key] === connection else { return }
            self.handshakes[key] = nil
            connection.cancel()
        }
    }

    private static func explain(_ error: NWError) -> String {
        // -65570: iPadOS menolak karena izin Jaringan Lokal belum diberikan.
        if case let .dns(code) = error, code == -65570 {
            return String(localized: "iPadOS has not allowed local network access yet. Turn it on in Settings > Privacy & Security > Local Network.")
        }
        return String(localized: "Wi-Fi is not ready yet: \(error.localizedDescription)")
    }
}
