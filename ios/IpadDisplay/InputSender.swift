import UIKit

/// Yang diterima laptop di luar protokol dasar. Laptop menyebutnya di `welcome`, dan app hanya
/// mengirim yang disebut.
struct LaptopFeatures: Equatable {
    var multitouch = false
    var rightClick = false
    var keys = false

    init() {}

    init(_ names: [String]) {
        multitouch = names.contains("multitouch")
        rightClick = names.contains("rightClick")
        keys = names.contains("keys")
    }
}

/// Mengirim sentuhan, Pencil, dan keyboard dari layar iPad ke laptop.
@MainActor
final class InputSender {
    var send: (([String: Any]) -> Void)?
    private(set) var features = LaptopFeatures()
    var pictureSize = CGSize(width: 1, height: 1) {
        didSet {
            translator.pictureWidth = Double(pictureSize.width)
            translator.pictureHeight = Double(pictureSize.height)
        }
    }

    private let translator = TouchTranslator()
    private var numbers: [ObjectIdentifier: Int] = [:]
    private var pencil: ObjectIdentifier?
    private var pressedKeys: Set<Int> = []
    private var decision: Task<Void, Never>?

    /// Gambar baru dimulai. Yang masih menempel dilepas dulu dengan cara lama, karena laptop tidak boleh
    /// melihat jari yang sama turun dua kali: GNOME Shell berhenti karenanya.
    func begin(_ features: LaptopFeatures) {
        reset()
        self.features = features
    }

    // MARK: Jari dan Pencil

    func began(_ touches: Set<UITouch>, _ place: (UITouch) -> TouchTranslator.Position) {
        for touch in touches {
            if touch.type == .pencil {
                // Telapak tangan yang menempel saat menulis bukan sentuhan.
                cancelFingers()
                pencil = ObjectIdentifier(touch)
                sendPencil("down", touch, place(touch))
                continue
            }
            guard pencil == nil, numbers[ObjectIdentifier(touch)] == nil else { continue }
            let number = (0...).first { !numbers.values.contains($0) } ?? 0
            numbers[ObjectIdentifier(touch)] = number
            if features.multitouch {
                sendTouches([(number, "down", place(touch))])
            } else {
                put(translator.began(number, at: place(touch), time: touch.timestamp))
            }
        }
        waitForSecondFinger()
    }

    func moved(_ touches: Set<UITouch>, _ event: UIEvent?, _ place: (UITouch) -> TouchTranslator.Position) {
        var changes: [(id: Int, position: TouchTranslator.Position)] = []
        for touch in touches {
            if ObjectIdentifier(touch) == pencil {
                // Pencil membaca lebih sering dari layar; titik di antaranya membuat garis tetap halus.
                for sample in event?.coalescedTouches(for: touch) ?? [touch] { sendPencil("move", sample, place(sample)) }
            } else if let number = numbers[ObjectIdentifier(touch)] {
                changes.append((number, place(touch)))
            }
        }
        guard !changes.isEmpty else { return }
        if features.multitouch {
            sendTouches(changes.map { ($0.id, "move", $0.position) })
        } else {
            put(translator.moved(changes))
        }
    }

    func ended(_ touches: Set<UITouch>, _ place: (UITouch) -> TouchTranslator.Position) {
        for touch in touches {
            if ObjectIdentifier(touch) == pencil {
                pencil = nil
                sendPencil("up", touch, place(touch))
            } else if let number = numbers.removeValue(forKey: ObjectIdentifier(touch)) {
                if features.multitouch {
                    sendTouches([(number, "up", place(touch))])
                } else {
                    put(translator.ended(number, at: place(touch), time: touch.timestamp))
                }
            }
        }
    }

    func cancelled(_ touches: Set<UITouch>, _ place: (UITouch) -> TouchTranslator.Position) {
        for touch in touches where ObjectIdentifier(touch) == pencil {
            pencil = nil
            sendPencil("up", touch, place(touch))
        }
        if touches.contains(where: { numbers[ObjectIdentifier($0)] != nil }) { cancelFingers() }
    }

    /// Pencil atau trackpad melayang di atas layar.
    func hovered(_ position: TouchTranslator.Position) {
        guard numbers.isEmpty, pencil == nil else { return }
        put([.pointer(phase: "moved", x: position.x, y: position.y)])
    }

    // MARK: Keyboard

    /// Mengirim kode tombol USB HID, jadi susunan hurufnya ditentukan laptop. Hasilnya: apakah tombolnya diambil.
    func key(_ usage: Int, down: Bool) -> Bool {
        guard features.keys else { return false }
        let changed = down ? pressedKeys.insert(usage).inserted : pressedKeys.remove(usage) != nil
        guard changed else { return true }
        send?(["type": "key", "usage": usage, "down": down])
        return true
    }

    /// Melepas semuanya, supaya tidak ada tombol yang tertinggal ditekan di laptop.
    func reset() {
        cancelFingers()
        pencil = nil
        for usage in pressedKeys { send?(["type": "key", "usage": usage, "down": false]) }
        pressedKeys.removeAll()
    }

    // MARK: Isi

    private func cancelFingers() {
        decision?.cancel()
        if features.multitouch {
            if !numbers.isEmpty { send?(["type": "touches", "cancel": true]) }
        } else {
            put(translator.cancelled())
        }
        numbers.removeAll()
    }

    private func waitForSecondFinger() {
        guard translator.isDeciding else { return }
        decision?.cancel()
        decision = Task { [weak self] in
            try? await Task.sleep(for: .seconds(TouchTranslator.patience))
            guard !Task.isCancelled, let self else { return }
            self.put(self.translator.waited())
        }
    }

    private func put(_ outputs: [TouchTranslator.Output]) {
        for output in outputs {
            switch output {
            case let .pointer(phase, x, y):
                send?(["type": "touch", "phase": phase, "x": fine(x), "y": fine(y)])
            case let .scroll(dx, dy):
                send?(["type": "scroll", "dx": fine(dx), "dy": fine(dy)])
            case .scrollEnded:
                // Laptop lama melihat scroll sejauh nol dan mengabaikannya.
                send?(["type": "scroll", "dx": 0, "dy": 0, "phase": "ended"])
            case let .secondaryClick(x, y):
                if features.rightClick { send?(["type": "click", "button": "right", "x": fine(x), "y": fine(y)]) }
            }
        }
    }

    private func sendTouches(_ points: [(id: Int, phase: String, position: TouchTranslator.Position)]) {
        send?(["type": "touches", "points": points.map { point -> [String: Any] in
            ["id": point.id, "phase": point.phase, "x": fine(point.position.x), "y": fine(point.position.y)]
        }])
    }

    private func sendPencil(_ phase: String, _ touch: UITouch, _ position: TouchTranslator.Position) {
        let pressure = touch.maximumPossibleForce > 0 ? Double(touch.force / touch.maximumPossibleForce) : 0
        send?([
            "type": "pencil", "phase": phase, "x": fine(position.x), "y": fine(position.y),
            "pressure": fine(pressure),
            // Sudut dalam radian: tegak lurus layar 1,57 dan rebah 0; arah 0 ke kanan.
            "altitude": fine(Double(touch.altitudeAngle)),
            "azimuth": fine(Double(touch.azimuthAngle(in: touch.view))),
        ])
    }

    private func fine(_ value: Double) -> Double { (value * 100_000).rounded() / 100_000 }
}
