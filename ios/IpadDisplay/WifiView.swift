import SwiftUI

/// Bagian Wi-Fi di halaman utama: sakelar, laptop yang boleh menyambung, dan pemasangan laptop baru.
struct WifiSection: View {
    @EnvironmentObject private var stream: StreamModel

    var body: some View {
        Section {
            Toggle("Wi-Fi connection", isOn: $stream.wifiOn)
            if stream.wifiOn {
                if let trouble = stream.wifiTrouble {
                    Label(trouble, systemImage: "exclamationmark.triangle")
                }
                ForEach(stream.laptops) { LaptopRow(laptop: $0) }
                Button("Pair a laptop") { stream.openPairing() }
            }
        } header: {
            Text("Wi-Fi")
        } footer: {
            Text(stream.wifiOn
                ? "Only laptops in this list can connect, and everything they send is encrypted."
                : "While this is off, the iPad can only be connected over the cable.")
        }
    }
}

struct LaptopRow: View {
    @EnvironmentObject private var stream: StreamModel
    @State private var asking = false
    let laptop: PairedLaptops.Laptop

    var body: some View {
        HStack {
            Label(laptop.name, systemImage: "laptopcomputer")
            Spacer()
            Button("Remove", role: .destructive) { asking = true }
                .buttonStyle(.borderless)
                .confirmationDialog("Remove \(laptop.name)?", isPresented: $asking, titleVisibility: .visible) {
                    Button("Remove", role: .destructive) { stream.forget(laptop) }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text("Its Wi-Fi connection will end. To use it again, pair it with a new code.")
                }
        }
    }
}

struct PairingView: View {
    @EnvironmentObject private var stream: StreamModel

    private var digits: String {
        guard let code = stream.pairingCode else { return "" }
        return "\(code.prefix(3)) \(code.suffix(3))"
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 24) {
                Text("Choose this iPad in Blood Display on the laptop, then type this code there.")
                    .multilineTextAlignment(.center)
                Text(digits)
                    .font(.system(size: 72, weight: .semibold, design: .rounded))
                    .monospacedDigit()
                    .textSelection(.disabled)
                    .accessibilityLabel(stream.pairingCode.map { $0.map(String.init).joined(separator: " ") } ?? "")
                Text("The code changes after every try. This page closes by itself after 3 minutes.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            .padding(32)
            .navigationTitle("Pair a laptop")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { stream.closePairing() }
                }
            }
        }
        .presentationDetents([.medium])
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                stream.checkPairing()
            }
        }
    }
}
