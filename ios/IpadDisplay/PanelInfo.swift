import QuartzCore
import UIKit

/// Ukuran panel dan refresh yang benar-benar terjadi, diukur dengan display link.
@MainActor
final class PanelInfo: NSObject, ObservableObject {
    @Published private(set) var pixels = CGSize.zero
    @Published private(set) var scale: CGFloat = 0
    @Published private(set) var maximumRate = 0
    @Published private(set) var measuredRate = 0.0

    private var link: CADisplayLink?
    private var windowStart: CFTimeInterval = 0
    private var ticks = 0

    func read(_ window: UIWindow) {
        guard let screen = window.windowScene?.screen else { return }
        scale = screen.nativeScale
        pixels = CGSize(width: (window.bounds.width * scale).rounded(),
                        height: (window.bounds.height * scale).rounded())
        maximumRate = screen.maximumFramesPerSecond
    }

    func startMeasuring() {
        guard link == nil else { return }
        ticks = 0
        windowStart = 0
        let link = CADisplayLink(target: self, selector: #selector(tick(_:)))
        link.add(to: .main, forMode: .common)
        self.link = link
    }

    func stopMeasuring() {
        link?.invalidate()
        link = nil
    }

    @objc private func tick(_ link: CADisplayLink) {
        if windowStart == 0 {
            windowStart = link.timestamp
            return
        }
        ticks += 1
        let elapsed = link.timestamp - windowStart
        if elapsed >= 1 {
            measuredRate = Double(ticks) / elapsed
            ticks = 0
            windowStart = link.timestamp
        }
    }
}
