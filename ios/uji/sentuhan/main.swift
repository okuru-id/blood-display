// Uji TouchTranslator tanpa iPad: swiftc IpadDisplay/TouchTranslator.swift uji/sentuhan/main.swift -o uji-sentuhan
import Foundation

typealias Output = TouchTranslator.Output

/// Layar 1000 x 1000 titik, gambarnya 2000 x 2000 piksel.
func at(_ x: Double, _ y: Double) -> TouchTranslator.Position {
    .init(x: x / 1000, y: y / 1000, screenX: x, screenY: y)
}

func fresh() -> TouchTranslator {
    let t = TouchTranslator()
    t.pictureWidth = 2000
    t.pictureHeight = 2000
    return t
}

func pointer(_ phase: String, _ x: Double, _ y: Double) -> Output { .pointer(phase: phase, x: x / 1000, y: y / 1000) }

var failed = 0
func check(_ what: String, _ got: [Output], _ wanted: [Output]) {
    let same = got.count == wanted.count && zip(got, wanted).allSatisfy { pair in
        switch pair {
        case let (.scroll(a, b), .scroll(c, d)): return abs(a - c) < 1e-6 && abs(b - d) < 1e-6
        case let (.pointer(p, a, b), .pointer(q, c, d)): return p == q && abs(a - c) < 1e-6 && abs(b - d) < 1e-6
        default: return pair.0 == pair.1
        }
    }
    print(same ? "LULUS  \(what)" : "GAGAL  \(what)\n  dapat \(got)\n  harus \(wanted)")
    if !same { failed += 1 }
}

var t = fresh()
check("ketuk", t.began(1, at: at(100, 100), time: 0) + t.ended(1, at: at(102, 100), time: 0.05),
      [pointer("began", 100, 100), pointer("ended", 100, 100)])
check("ketuk ganda kena titik yang sama", t.began(1, at: at(110, 95), time: 0.2) + t.ended(1, at: at(110, 95), time: 0.25),
      [pointer("began", 100, 100), pointer("ended", 100, 100)])
check("ketukan jauh tidak ditarik", t.began(1, at: at(300, 95), time: 0.4) + t.ended(1, at: at(300, 95), time: 0.45),
      [pointer("began", 300, 95), pointer("ended", 300, 95)])

t = fresh()
check("seret cepat", t.began(1, at: at(100, 100), time: 0) + t.moved([(1, at(104, 100))]) + t.moved([(1, at(150, 100))]) + t.ended(1, at: at(160, 100), time: 0.1),
      [pointer("began", 100, 100), pointer("moved", 150, 100), pointer("moved", 160, 100), pointer("ended", 160, 100)])

t = fresh()
check("tekan lama lalu seret", t.began(1, at: at(100, 100), time: 0) + t.waited() + t.moved([(1, at(102, 100))]) + t.moved([(1, at(104, 100))]) + t.moved([(1, at(105, 100))]) + t.ended(1, at: at(105, 100), time: 2),
      [pointer("began", 100, 100), pointer("moved", 104, 100), pointer("moved", 105, 100), pointer("ended", 105, 100)])

t = fresh()
check("ketuk pelan dua kali tetap satu titik",
      t.began(1, at: at(100, 100), time: 0) + t.waited() + t.ended(1, at: at(101, 101), time: 0.12)
          + t.began(1, at: at(112, 104), time: 0.3) + t.waited() + t.ended(1, at: at(113, 104), time: 0.42),
      [pointer("began", 100, 100), pointer("ended", 100, 100), pointer("began", 100, 100), pointer("ended", 100, 100)])

t = fresh()
check("dua jari scroll tanpa klik",
      t.began(1, at: at(400, 500), time: 0) + t.began(2, at: at(500, 500), time: 0.03) + t.waited()
          + t.moved([(1, at(400, 480)), (2, at(500, 480))]) + t.moved([(1, at(400, 470)), (2, at(500, 470))])
          + t.ended(1, at: at(400, 470), time: 0.5) + t.moved([(2, at(700, 700))]) + t.ended(2, at: at(700, 700), time: 0.6),
      [pointer("moved", 450, 500), .scroll(dx: 0, dy: -40), .scroll(dx: 0, dy: -20), .scrollEnded])
check("sesudah scroll, ketuk biasa lagi", t.began(3, at: at(10, 10), time: 1) + t.ended(3, at: at(10, 10), time: 1.05),
      [pointer("began", 10, 10), pointer("ended", 10, 10)])

t = fresh()
check("dua jari mengetuk jadi klik kanan",
      t.began(1, at: at(400, 500), time: 0) + t.began(2, at: at(500, 500), time: 0.02) + t.ended(2, at: at(500, 500), time: 0.1) + t.ended(1, at: at(400, 500), time: 0.11),
      [pointer("moved", 450, 500), .secondaryClick(x: 0.45, y: 0.5)])

t = fresh()
check("dua jari diam lama bukan klik",
      t.began(1, at: at(400, 500), time: 0) + t.began(2, at: at(500, 500), time: 0.02) + t.ended(2, at: at(500, 500), time: 1) + t.ended(1, at: at(400, 500), time: 1),
      [pointer("moved", 450, 500)])

t = fresh()
check("jari kedua tidak mengganggu seretan",
      t.began(1, at: at(100, 100), time: 0) + t.waited() + t.began(2, at: at(500, 500), time: 0.5) + t.moved([(1, at(200, 100)), (2, at(600, 500))]) + t.ended(2, at: at(600, 500), time: 0.6) + t.ended(1, at: at(200, 100), time: 0.7),
      [pointer("began", 100, 100), pointer("moved", 200, 100), pointer("ended", 200, 100)])

t = fresh()
check("dibatalkan saat menekan", t.began(1, at: at(100, 100), time: 0) + t.waited() + t.cancelled() + t.ended(1, at: at(100, 100), time: 1),
      [pointer("began", 100, 100), pointer("cancelled", 100, 100)])
check("dibatalkan sebelum menekan", t.began(1, at: at(100, 100), time: 2) + t.cancelled() + t.waited(), [])

print("\(failed) gagal")
exit(failed == 0 ? 0 : 1)
