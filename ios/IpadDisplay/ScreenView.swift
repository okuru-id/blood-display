import AVFoundation
import SwiftUI
import UIKit

/// Layar laptop: video, dan penunjuk mouse di lapisan terpisah di atasnya supaya tetap bergerak
/// mulus walau gambarnya diam.
final class ScreenView: UIView {
    /// Ukuran jendela berubah, termasuk saat iPad diputar.
    var onResize: ((UIWindow) -> Void)?

    var videoSize = CGSize.zero {
        didSet { if videoSize != oldValue { setNeedsLayout() } }
    }

    private let video: CALayer
    private let pointer = CALayer()
    private var spot = CursorSpot()
    private var picture: CursorPicture?
    private var reported = CGSize.zero

    init(video: CALayer) {
        self.video = video
        super.init(frame: .zero)
        backgroundColor = .black
        layer.addSublayer(video)
        layer.addSublayer(pointer)
        pointer.isHidden = true
        pointer.contentsGravity = .resize
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("tidak dipakai") }

    func move(to spot: CursorSpot) {
        self.spot = spot
        placePointer()
    }

    func setPointer(_ picture: CursorPicture) {
        guard let image = UIImage(data: picture.png)?.cgImage else { return }
        self.picture = picture
        withoutAnimation { pointer.contents = image }
        placePointer()
    }

    func reset() {
        spot = CursorSpot()
        picture = nil
        withoutAnimation {
            pointer.contents = nil
            pointer.isHidden = true
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        withoutAnimation { video.frame = bounds }
        placePointer()
        report()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        report()
    }

    /// Bagian layar yang ditempati video. Tidak penuh hanya kalau bentuknya beda dari panel.
    private var videoArea: CGRect {
        guard videoSize.width > 0, videoSize.height > 0, !bounds.isEmpty else { return bounds }
        return AVMakeRect(aspectRatio: videoSize, insideRect: bounds)
    }

    private func placePointer() {
        let area = videoArea
        withoutAnimation {
            guard let picture, spot.visible else {
                pointer.isHidden = true
                return
            }
            pointer.isHidden = false
            pointer.bounds = CGRect(x: 0, y: 0, width: picture.width * area.width, height: picture.height * area.height)
            pointer.anchorPoint = CGPoint(x: picture.anchorX, y: picture.anchorY)
            pointer.position = CGPoint(x: area.minX + spot.x * area.width, y: area.minY + spot.y * area.height)
        }
    }

    private func withoutAnimation(_ change: () -> Void) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        change()
        CATransaction.commit()
    }

    private func report() {
        guard let window, window.bounds.size != reported else { return }
        reported = window.bounds.size
        // Lewat antrean, supaya SwiftUI tidak diubah saat sedang menata tampilan.
        DispatchQueue.main.async { [weak self] in self?.onResize?(window) }
    }
}

/// Selalu tampilan yang sama, karena videonya terikat ke sana.
struct ScreenContainer: UIViewRepresentable {
    let view: ScreenView

    func makeUIView(context: Context) -> ScreenView { view }
    func updateUIView(_ view: ScreenView, context: Context) {}
}
