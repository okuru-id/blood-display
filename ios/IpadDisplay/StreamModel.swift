import Foundation
import UIKit

/// Menghubungkan sambungan laptop dengan tampilan.
@MainActor
final class StreamModel: ObservableObject {
    enum State: Equatable {
        case starting
        case waiting
        case blocked(String)
        case playing(width: Int, height: Int)
    }

    @Published private(set) var state = State.starting
    @Published private(set) var report: StreamStats.Report?
    /// Sambungan baru saja putus, dan gambar terakhir masih ditahan.
    @Published private(set) var isInterrupted = false
    @Published private(set) var wifiTrouble: String?
    @Published private(set) var laptops: [PairedLaptops.Laptop] = []
    /// Kode yang sedang ditampilkan, selama halaman pemasangan terbuka.
    @Published private(set) var pairingCode: String?
    @Published var wifiOn = UserDefaults.standard.bool(forKey: "wifi") {
        didSet {
            guard wifiOn != oldValue else { return }
            UserDefaults.standard.set(wifiOn, forKey: "wifi")
            wifiTrouble = nil
            server.setWifi(wifiOn)
        }
    }

    let screen: ScreenView

    private let server = LaptopServer()
    private let output = VideoOutput()
    private let pointer = PointerFeed()
    private let input = InputSender()
    private let log: AppLog
    private var panel: LaptopServer.Panel?
    private var active = false
    private var resize: Task<Void, Never>?
    private var givingUp: Task<Void, Never>?

    /// Laptop mencoba lagi dalam sepersekian detik. Selama ini halaman utama tidak ditampilkan, supaya
    /// putus sebentar tidak terlihat seperti app yang tertutup.
    private static let patience = Duration.seconds(4)

    init(log: AppLog) {
        self.log = log
        screen = ScreenView(video: output.layer)
        let output = output
        let pointer = pointer
        let screen = screen
        server.onPicture = { output.show($0) }
        server.onCursor = { spot in pointer.put(spot) { screen.move(to: $0) } }
        server.onCursorPicture = { picture in DispatchQueue.main.async { screen.setPointer(picture) } }
        let server = server
        input.send = { server.sendInput($0) }
        server.onEvent = { [weak self] event in
            MainActor.assumeIsolated { self?.handle(event) }
        }
        laptops = server.laptops.all
        server.laptops.onChange = { [weak self] list in DispatchQueue.main.async { self?.laptops = list } }
        server.desk.onChange = { [weak self] code in DispatchQueue.main.async { self?.pairingCode = code } }
        #if targetEnvironment(simulator)
        let test = ProcessInfo.processInfo.environment
        if let code = test["UJI_KODE"].flatMap({ Int($0) }) {
            server.desk.fixedCode = code
            wifiOn = true
            if test["UJI_PASANGKAN"] == "1" {
                // Seperti orang yang menekan tombolnya: sesudah halaman utama tampil.
                DispatchQueue.main.asyncAfter(deadline: .now() + 3) { [weak self] in self?.openPairing() }
            }
        }
        #endif
        server.setWifi(wifiOn)
    }

    func openPairing() { server.desk.open() }
    func closePairing() { server.desk.close() }
    /// Halamannya tertutup sendiri kalau waktunya habis.
    func checkPairing() { server.desk.tick() }

    func forget(_ laptop: PairedLaptops.Laptop) {
        log.add(String(localized: "laptop removed from the Wi-Fi list: \(laptop.name)"))
        server.forget(laptop)
    }

    var isPlaying: Bool {
        if case .playing = state { return true }
        return false
    }

    /// Ukuran jendela yang dilaporkan ke laptop, dalam piksel panel.
    func read(_ window: UIWindow) {
        guard let device = window.windowScene?.screen else { return }
        let new = LaptopServer.Panel(
            width: Int((window.bounds.width * device.nativeScale).rounded()),
            height: Int((window.bounds.height * device.nativeScale).rounded()),
            scale: Double(device.nativeScale),
            maximumRate: device.maximumFramesPerSecond)
        guard new != panel, new.width > 1, new.height > 1 else { return }
        let first = panel == nil
        panel = new
        if first {
            startIfPossible()
            return
        }
        // Saat iPad diputar ukurannya bisa berubah beberapa kali; laptop cukup tahu yang terakhir.
        resize?.cancel()
        resize = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
            self?.log.add(String(localized: "the window is now \("\(new.width)x\(new.height)")"))
            self?.server.update(new)
        }
    }

    func appBecameActive() {
        active = true
        startIfPossible()
    }

    /// iPadOS membekukan app di belakang layar, jadi laptop diberi tahu lebih dulu.
    func appWentToBackground() {
        active = false
        input.reset()
        server.stop("sleeping")
        state = .starting
        finishPlaying()
    }

    private func startIfPossible() {
        guard active, let panel else { return }
        server.start(panel)
    }

    private func handle(_ event: LaptopServer.Event) {
        switch event {
        case .listening:
            log.add(String(localized: "waiting for the laptop on port \(String(Wire.port))"))
            if !isPlaying { state = .waiting }
        case let .cannotListen(why):
            log.add(why)
            state = .blocked(why)
        case let .playing(width, height, features):
            log.add(String(localized: "receiving the laptop's screen, \("\(width)x\(height)")"))
            screen.videoSize = CGSize(width: width, height: height)
            input.pictureSize = screen.videoSize
            input.reset()
            server.directInputToActive()
            input.features = features
            screen.input = input
            screen.becomeFirstResponder()
            givingUp?.cancel()
            isInterrupted = false
            // Halaman utama tertutup layar laptop, jadi kodenya tidak boleh terus berlaku.
            closePairing()
            state = .playing(width: width, height: height)
            UIApplication.shared.isIdleTimerDisabled = true
        case let .stopped(why):
            log.add(String(localized: "connection ended: \(why)"))
            // Sesudah app ke belakang layar, semuanya sudah dibereskan.
            guard active, isPlaying else { return }
            holdLastPicture()
        case let .wifi(.ready(port)):
            wifiTrouble = nil
            log.add(String(localized: "Wi-Fi ready on port \(String(port))"))
        case let .wifi(.trouble(why)):
            if wifiTrouble != why { log.add(why) }
            wifiTrouble = why
        case let .paired(name):
            log.add(String(localized: "laptop paired: \(name)"))
        case let .note(text):
            log.add(text)
        case let .report(report):
            self.report = report
        }
    }

    private func holdLastPicture() {
        isInterrupted = true
        input.reset()
        screen.input = nil
        givingUp?.cancel()
        givingUp = Task { [weak self] in
            try? await Task.sleep(for: Self.patience)
            guard !Task.isCancelled, let self else { return }
            self.state = .waiting
            self.finishPlaying()
        }
    }

    private func finishPlaying() {
        givingUp?.cancel()
        isInterrupted = false
        UIApplication.shared.isIdleTimerDisabled = false
        report = nil
        input.reset()
        screen.input = nil
        screen.resignFirstResponder()
        pointer.reset()
        screen.reset()
        output.clear()
    }
}

/// Meneruskan letak penunjuk ke antrean utama. Kalau antreannya sibuk, hanya letak terbaru yang
/// digambar; yang lama tidak ditumpuk.
final class PointerFeed {
    private let lock = NSLock()
    private var latest = CursorSpot()
    private var waiting = false

    func put(_ spot: CursorSpot, draw: @escaping (CursorSpot) -> Void) {
        let schedule = lock.withLock { () -> Bool in
            // Letak yang disusul letak lebih baru sudah tidak berguna.
            if spot.sequence != 0 && spot.source == latest.source && spot.sequence <= latest.sequence { return false }
            latest = spot
            defer { waiting = true }
            return !waiting
        }
        guard schedule else { return }
        DispatchQueue.main.async {
            let spot = self.lock.withLock { () -> CursorSpot in
                self.waiting = false
                return self.latest
            }
            draw(spot)
        }
    }

    func reset() {
        lock.withLock { latest = CursorSpot() }
    }
}
