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

    private var size: String {
        // Sebagai teks, supaya angkanya tidak diberi pemisah ribuan.
        let numbers = "\(Int(panel.pixels.width)) x \(Int(panel.pixels.height))"
        return String(localized: "\(numbers) pixels")
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    connection
                    Toggle("Show numbers while connected", isOn: $showsNumbers)
                } header: {
                    Text("Laptop")
                } footer: {
                    Text("To stop, press Disconnect on the laptop.")
                }
                WifiSection()
                Section("Panel") {
                    LabeledContent("Window size", value: size)
                    LabeledContent("Scale", value: String(format: "%.1f", panel.scale))
                    LabeledContent("Maximum refresh rate", value: "\(panel.maximumRate) Hz")
                    LabeledContent("Measured refresh rate", value: String(format: "%.1f Hz", panel.measuredRate))
                }
                Section("App") {
                    LabeledContent("Version", value: version)
                    LabeledContent("iPadOS", value: UIDevice.current.systemVersion)
                }
                Section {
                    if log.lines.isEmpty {
                        Text("No entries yet").foregroundStyle(.secondary)
                    } else {
                        Text(log.text)
                            .font(.system(.footnote, design: .monospaced))
                            .textSelection(.enabled)
                    }
                    ShareLink("Share log", item: log.text)
                        .disabled(log.lines.isEmpty)
                } header: {
                    Text("Log")
                }
                Section {
                    Button("Make a test crash", role: .destructive) { askingToCrash = true }
                } footer: {
                    Text("The app will close by itself. Its report is then fetched from Ubuntu, to make sure that crashes can be read without a Mac.")
                }
            }
            .navigationTitle("Blood Display")
        }
        .sheet(isPresented: Binding { stream.pairingCode != nil } set: { if !$0 { stream.closePairing() } }) {
            PairingView().environmentObject(stream)
        }
        .confirmationDialog("Close the app with a test crash?", isPresented: $askingToCrash, titleVisibility: .visible) {
            Button("Crash", role: .destructive) { fatalError("Crash uji dari tombol") }
            Button("Cancel", role: .cancel) {}
        }
    }

    @ViewBuilder private var connection: some View {
        switch stream.state {
        case .starting, .playing:
            Label("Setting up the connection", systemImage: "hourglass")
        case .waiting:
            Label(stream.wifiOn ? "Ready. Press Connect in Blood Display on the laptop." : "Ready. Plug in the cable, then press Connect in Blood Display on the laptop.", systemImage: "cable.connector")
        case let .blocked(why):
            Label(why, systemImage: "exclamationmark.triangle")
        }
    }
}
