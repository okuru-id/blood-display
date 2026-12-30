import SwiftUI

/// Bagian Wi-Fi di halaman utama: sakelar, laptop yang boleh menyambung, dan pemasangan laptop baru.
struct WifiSection: View {
    @EnvironmentObject private var stream: StreamModel

    var body: some View {
        Section {
            Toggle("Sambungan Wi-Fi", isOn: $stream.wifiOn)
            if stream.wifiOn {
                if let trouble = stream.wifiTrouble {
                    Label(trouble, systemImage: "exclamationmark.triangle")
                }
                ForEach(stream.laptops) { LaptopRow(laptop: $0) }
                Button("Pasangkan laptop") { stream.openPairing() }
            }
        } header: {
            Text("Wi-Fi")
        } footer: {
            Text(stream.wifiOn
                ? "Hanya laptop di daftar ini yang bisa menyambung, dan semua datanya bersandi."
                : "Saat mati, iPad hanya bisa disambungkan lewat kabel.")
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
            Button("Hapus", role: .destructive) { asking = true }
                .buttonStyle(.borderless)
                .confirmationDialog("Hapus \(laptop.name)?", isPresented: $asking, titleVisibility: .visible) {
                    Button("Hapus", role: .destructive) { stream.forget(laptop) }
                    Button("Batal", role: .cancel) {}
                } message: {
                    Text("Sambungan Wi-Fi-nya diputus. Untuk memakainya lagi, pasangkan ulang dengan kode baru.")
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
                Text("Pilih iPad ini di Blood Display pada laptop, lalu ketik kode ini di sana.")
                    .multilineTextAlignment(.center)
                Text(digits)
                    .font(.system(size: 72, weight: .semibold, design: .rounded))
                    .monospacedDigit()
                    .textSelection(.disabled)
                    .accessibilityLabel(stream.pairingCode.map { $0.map(String.init).joined(separator: " ") } ?? "")
                Text("Kode berganti setiap kali dicoba. Halaman ini tertutup sendiri sesudah 3 menit.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            .padding(32)
            .navigationTitle("Pasangkan laptop")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Tutup") { stream.closePairing() }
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
