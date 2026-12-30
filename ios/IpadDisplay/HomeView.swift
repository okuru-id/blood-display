import SwiftUI
import UIKit

struct HomeView: View {
    @EnvironmentObject private var log: AppLog
    @EnvironmentObject private var panel: PanelInfo
    @EnvironmentObject private var stream: StreamModel
    @AppStorage("angka") private var showsNumbers = false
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
                Section {
                    connection
                    Toggle("Tampilkan angka saat tersambung", isOn: $showsNumbers)
                } header: {
                    Text("Laptop")
                } footer: {
                    Text("Untuk berhenti, tekan Putuskan di laptop.")
                }
                WifiSection()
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
            .navigationTitle("Blood Display")
        }
        .sheet(isPresented: Binding { stream.pairingCode != nil } set: { if !$0 { stream.closePairing() } }) {
            PairingView().environmentObject(stream)
        }
        .confirmationDialog("Tutup app dengan crash uji?", isPresented: $askingToCrash, titleVisibility: .visible) {
            Button("Buat crash", role: .destructive) { fatalError("Crash uji dari tombol") }
            Button("Batal", role: .cancel) {}
        }
    }

    @ViewBuilder private var connection: some View {
        switch stream.state {
        case .starting, .playing:
            Label("Menyiapkan sambungan", systemImage: "hourglass")
        case .waiting:
            Label(stream.wifiOn ? "Siap. Tekan Sambungkan di Blood Display pada laptop." : "Siap. Colok kabel, lalu tekan Sambungkan di Blood Display pada laptop.", systemImage: "cable.connector")
        case let .blocked(why):
            Label(why, systemImage: "exclamationmark.triangle")
        }
    }
}
