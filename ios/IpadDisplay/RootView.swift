import SwiftUI

/// Layar laptop kalau tersambung, dan halaman utama kalau tidak.
struct RootView: View {
    @EnvironmentObject private var log: AppLog
    @EnvironmentObject private var panel: PanelInfo
    @EnvironmentObject private var stream: StreamModel
    @Environment(\.scenePhase) private var scenePhase
    @AppStorage("angka") private var showsNumbers = false

    var body: some View {
        ZStack(alignment: .topTrailing) {
            // Tetap ada di belakang halaman utama: dari sinilah ukuran layar yang sebenarnya dibaca.
            ScreenContainer(view: stream.screen).ignoresSafeArea()
            if !stream.isPlaying {
                HomeView()
            } else if showsNumbers {
                NumbersView(report: stream.report)
            }
            if stream.isInterrupted {
                Label("Reconnecting", systemImage: "cable.connector")
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                    .background(.regularMaterial, in: Capsule())
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .allowsHitTesting(false)
            }
        }
        .statusBarHidden(stream.isPlaying)
        .persistentSystemOverlays(stream.isPlaying ? .hidden : .automatic)
        .defersSystemGestures(on: stream.isPlaying ? .all : [])
        .onAppear {
            stream.screen.onResize = { window in
                panel.read(window)
                stream.read(window)
            }
        }
        .onChange(of: scenePhase, initial: true) { _, phase in
            switch phase {
            case .active:
                log.setRunning(true)
                stream.appBecameActive()
                if !stream.isPlaying { panel.startMeasuring() }
            case .background:
                log.setRunning(false)
                log.add(String(localized: "the app went to the background"))
                stream.appWentToBackground()
                panel.stopMeasuring()
            default:
                log.add(String(localized: "the app is inactive for a moment"))
            }
        }
        .onChange(of: stream.isPlaying) { _, playing in
            // Pengukur refresh membangunkan antrean utama tiap gambar, jadi mati selama menampilkan layar.
            if playing { panel.stopMeasuring() } else if scenePhase == .active { panel.startMeasuring() }
        }
    }
}

/// Angka di pojok layar, untuk membandingkan jeda.
struct NumbersView: View {
    let report: StreamStats.Report?

    var body: some View {
        Text(text)
            .font(.system(.caption, design: .monospaced))
            .foregroundStyle(.white)
            .padding(8)
            .background(.black.opacity(0.6), in: RoundedRectangle(cornerRadius: 8))
            .padding(12)
            .allowsHitTesting(false)
    }

    private var text: String {
        guard let report else { return String(localized: "measuring") }
        func ms(_ value: Double?) -> String { value.map { String(format: "%.0f ms", $0) } ?? "?" }
        let speed = String(format: "%.0f fps  %.1f Mbps", report.fps, report.mbps)
        let delay = String(localized: "delay \(ms(report.delay50)), worst \(ms(report.delay95))")
        let decoding = String(localized: "decoding \(ms(report.decode50))")
        return [speed, delay, decoding].joined(separator: "\n")
    }
}
