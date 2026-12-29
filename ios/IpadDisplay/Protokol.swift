import Foundation

/// Letak penunjuk mouse, sebagai bagian dari lebar dan tinggi gambar (0 sampai 1).
struct CursorSpot {
    var x = 0.0
    var y = 0.0
    var visible = false
    /// Nomor urut; 0 berarti tidak dinomori.
    var sequence: UInt64 = 0
    /// Sambungan asalnya. Nomor urut hanya bisa dibandingkan di sambungan yang sama.
    var source: ObjectIdentifier?
}

/// Gambar penunjuk mouse. Ukuran dan titik tunjuknya juga berupa bagian, bukan piksel.
struct CursorPicture {
    var png: Data
    var width: Double
    var height: Double
    var anchorX: Double
    var anchorY: Double
}

/// Satu pesan dari laptop.
enum LaptopMessage {
    /// Gambar H.264 dalam bentuk Annex B, dan jam laptop (ms) saat gambarnya diambil.
    case video(Data, capturedAt: Double?)
    /// Salam laptop, bersama kemampuan tambahan yang diterimanya.
    case welcome(features: [String])
    case streamConfig(codec: String, width: Int, height: Int)
    case cursor(CursorSpot)
    case cursorPicture(CursorPicture)
    /// Jawaban ping: jam iPad yang dulu dikirim, dan jam laptop saat menjawab, keduanya ms.
    case pong(sent: Double, laptop: Double)
    /// Pemasangan laptop lewat Wi-Fi: `pairStart` dan lanjutannya.
    case pairing(kind: String, round: Int?, value: Data?, name: String)
    /// Laptop dihapus dari daftar atas permintaannya sendiri.
    case unpair
    case other(String)
}

/// Bentuk data di sambungan: panjang 4 byte big-endian, lalu isinya. Isi berupa JSON, atau video
/// yang boleh didahului JSON kecil berisi waktu. Video selalu mengandung byte nol dan JSON tidak pernah.
enum Wire {
    static let port: UInt16 = 9000
    /// Satu gambar kunci ukuran penuh jauh di bawah ini. Lebih besar berarti datanya kacau.
    static let largestFrame = 16 * 1024 * 1024

    static func frame(_ message: [String: Any]) -> Data {
        guard let body = try? JSONSerialization.data(withJSONObject: message) else { return Data() }
        var length = UInt32(body.count).bigEndian
        var out = Data(bytes: &length, count: 4)
        out.append(body)
        return out
    }

    static func parse(_ payload: Data) -> LaptopMessage {
        guard let zero = payload.firstIndex(of: 0) else { return parseJSON(payload) }
        let stamp = zero == payload.startIndex ? nil : object(payload[payload.startIndex..<zero])
        return .video(payload[zero...], capturedAt: number(stamp?["cap"]))
    }

    private static func parseJSON(_ data: Data) -> LaptopMessage {
        guard let message = object(data), let kind = message["type"] as? String else { return .other("?") }
        switch kind {
        case "welcome":
            return .welcome(features: message["features"] as? [String] ?? [])
        case "streamConfig":
            return .streamConfig(codec: message["codec"] as? String ?? "h264",
                                 width: Int(clamped(number(message["width"]) ?? 0, 0, 16384)),
                                 height: Int(clamped(number(message["height"]) ?? 0, 0, 16384)))
        case "cursor":
            var spot = CursorSpot()
            spot.visible = (number(message["v"]) ?? 1) != 0
            spot.x = clamped(number(message["x"]) ?? 0, 0, 1)
            spot.y = clamped(number(message["y"]) ?? 0, 0, 1)
            spot.sequence = UInt64(clamped(number(message["s"]) ?? 0, 0, 1e15))
            return .cursor(spot)
        case "cursorImg":
            guard let text = message["png"] as? String, let png = Data(base64Encoded: text) else { return .other(kind) }
            return .cursorPicture(CursorPicture(
                png: png,
                width: clamped(number(message["nw"]) ?? 0, 0, 1),
                height: clamped(number(message["nh"]) ?? 0, 0, 1),
                anchorX: clamped(number(message["ax"]) ?? 0, 0, 1),
                anchorY: clamped(number(message["ay"]) ?? 0, 0, 1)))
        case "pong":
            guard let sent = number(message["t"]), let laptop = number(message["mt"]) else { return .other(kind) }
            return .pong(sent: sent, laptop: laptop)
        case "pairStart", "pairCommit", "pairOpen", "pairDone", "pairFailed":
            let value = (message["c"] ?? message["n"]) as? String
            return .pairing(kind: kind, round: number(message["i"]).flatMap { Int(exactly: $0) },
                            value: value.flatMap(Data.init(hex:)), name: message["name"] as? String ?? "")
        case "unpair":
            return .unpair
        default:
            return .other(kind)
        }
    }

    private static func object(_ data: Data) -> [String: Any]? {
        (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    private static func number(_ value: Any?) -> Double? {
        guard let value = (value as? NSNumber)?.doubleValue, value.isFinite else { return nil }
        return value
    }

    private static func clamped(_ value: Double, _ low: Double, _ high: Double) -> Double {
        min(max(value, low), high)
    }
}
