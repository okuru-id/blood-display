import SwiftUI
import UIKit

struct HomeView: View {
    @EnvironmentObject private var log: AppLog
    @EnvironmentObject private var panel: PanelInfo
    @Environment(\.scenePhase) private var scenePhase
    @State private var askingToCrash = false

    private var version: String {
        let info = Bundle.main.infoDictionary
        let short = info?["CFBundleShortVersionString"] as? String ?? "?"
        let build = info?["CFBundleVersion"] as? String ?? "?"
        return "\(short) (\(build))"
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Panel") {
                    LabeledContent("Ukuran jendela", value: "\(Int(panel.pixels.width)) x \(Int(panel.pixels.height)) piksel")
                    LabeledContent("Skala", value: String(format: "%.1f", panel.scale))
                    LabeledContent("Refresh maksimum", value: "\(panel.maximumRate) Hz")
                    LabeledContent("Refresh terukur", value: String(format: "%.1f Hz", panel.measuredRate))
                }
                Section("App") {
                    LabeledContent("Versi", value: version)
                    LabeledContent("iPadOS", value: UIDevice.current.systemVersion)
                }
                Section {
                    if log.lines.isEmpty {
                        Text("Belum ada catatan").foregroundStyle(.secondary)
                    } else {
                        Text(log.text)
                            .font(.system(.footnote, design: .monospaced))
                            .textSelection(.enabled)
                    }
                    ShareLink("Bagikan catatan", item: log.text)
                        .disabled(log.lines.isEmpty)
                } header: {
                    Text("Catatan")
                }
                Section {
                    Button("Buat crash uji", role: .destructive) { askingToCrash = true }
                } footer: {
                    Text("App akan tertutup sendiri. Laporannya diambil dari Ubuntu untuk memastikan crash bisa dibaca tanpa Mac.")
                }
            }
            .navigationTitle("iPad Display")
        }
        .background(WindowReader { window in
            panel.read(window)
            log.add("jendela \(Int(panel.pixels.width))x\(Int(panel.pixels.height)), skala \(panel.scale), maksimum \(panel.maximumRate) Hz")
        })
        .onChange(of: scenePhase, initial: true) { _, phase in
            log.add("keadaan app: \(phase)")
            if phase == .active { panel.startMeasuring() } else { panel.stopMeasuring() }
        }
        .confirmationDialog("Tutup app dengan crash uji?", isPresented: $askingToCrash, titleVisibility: .visible) {
            Button("Buat crash", role: .destructive) { fatalError("Crash uji dari tombol") }
            Button("Batal", role: .cancel) {}
        }
    }
}
