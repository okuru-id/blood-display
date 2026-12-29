import SwiftUI
import UIKit

/// Memberi tahu jendela tempat app tampil, saat muncul dan setiap ukurannya berubah.
struct WindowReader: UIViewRepresentable {
    let onChange: (UIWindow) -> Void

    func makeUIView(context: Context) -> ReaderView {
        let view = ReaderView()
        view.isUserInteractionEnabled = false
        view.onChange = onChange
        return view
    }

    func updateUIView(_ view: ReaderView, context: Context) {
        view.onChange = onChange
    }

    final class ReaderView: UIView {
        var onChange: ((UIWindow) -> Void)?
        private var reported = CGSize.zero

        override func didMoveToWindow() {
            super.didMoveToWindow()
            report()
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            report()
        }

        private func report() {
            guard let window, window.bounds.size != reported else { return }
            reported = window.bounds.size
            // Lewat antrean, supaya SwiftUI tidak diubah saat sedang menata tampilan.
            DispatchQueue.main.async { [weak self] in self?.onChange?(window) }
        }
    }
}
