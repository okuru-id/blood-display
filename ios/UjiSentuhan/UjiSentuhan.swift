import XCTest

/// Menyentuh layar sungguhan di simulator. `uji/uji_sentuhan.py` berperan sebagai laptop dan memeriksa
/// pesan yang sampai. Jeda di antara isyarat dipakai skrip itu untuk memisahkannya.
final class UjiSentuhan: XCTestCase {
    func testIsyarat() throws {
        continueAfterFailure = true
        let app = XCUIApplication()
        app.launch()
        // Judul halaman utama hilang begitu layar laptop tampil.
        let home = app.staticTexts["Blood Display"].firstMatch
        XCTAssertTrue(home.waitForExistence(timeout: 30))
        XCTAssertTrue(home.waitForNonExistence(timeout: 60))
        sleep(2)

        func point(_ x: Double, _ y: Double) -> XCUICoordinate {
            app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y))
        }
        point(0.25, 0.25).tap()
        sleep(2)
        point(0.3, 0.3).press(forDuration: 0.5, thenDragTo: point(0.7, 0.6))
        sleep(2)
        app.windows.firstMatch.twoFingerTap()
        sleep(2)
        app.typeKey("a", modifierFlags: .shift)
        sleep(2)
        app.windows.firstMatch.twoFingerTap()
        sleep(2)
        // Selama jari menempel, skrip laptop memulai ulang gambar, menyambung ulang, lalu memindahkan
        // app ke belakang layar.
        for _ in 0..<2 {
            point(0.4, 0.4).press(forDuration: 3)
            sleep(3)
            point(0.6, 0.6).tap()
            sleep(3)
        }
        // Lebih lama, karena memindahkan app di mesin yang sibuk butuh beberapa detik.
        point(0.4, 0.4).press(forDuration: 20)
        sleep(8)
    }

    /// Menyalakan Wi-Fi, melihat kode pemasangan, lalu mematikannya lagi, dalam kedua bahasa. iPad yang
    /// berbahasa lain mendapat bahasa Inggris, kecuali Indonesia ada di daftar bahasanya.
    func testPasangkan() throws {
        continueAfterFailure = false
        try pasangkan("en", bahasa: "en", "Wi-Fi connection", "Pair a laptop", "Close", "Log")
        try pasangkan("id", bahasa: "id", "Sambungan Wi-Fi", "Pasangkan laptop", "Tutup", "Catatan")
        try pasangkan("ja", bahasa: "ja", "Wi-Fi connection", "Pair a laptop", "Close", "Log")
        try pasangkan("ja-id", bahasa: "ja, id, en", "Sambungan Wi-Fi", "Pasangkan laptop", "Tutup", "Catatan")
    }

    private func pasangkan(_ nama: String, bahasa: String, _ sakelar: String, _ pasang: String, _ tutup: String, _ catatan: String) throws {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(\(bahasa))"]
        app.launch()
        let wifi = app.switches[sakelar].firstMatch
        XCTAssertTrue(wifi.waitForExistence(timeout: 30), nama)
        let knob = wifi.switches.firstMatch.exists ? wifi.switches.firstMatch : wifi
        let pair = app.buttons[pasang].firstMatch
        // Uji sebelumnya mungkin meninggalkannya menyala.
        if pair.exists { knob.tap() }
        XCTAssertTrue(pair.waitForNonExistence(timeout: 10), nama)
        try potret("\(nama)-utama")
        knob.tap()
        XCTAssertTrue(pair.waitForExistence(timeout: 10), nama)
        pair.tap()
        let six = NSPredicate(format: "label MATCHES %@", "([0-9] ){5}[0-9]")
        XCTAssertTrue(app.staticTexts.matching(six).firstMatch.waitForExistence(timeout: 10), nama)
        sleep(1)
        try potret("\(nama)-kode")
        app.buttons[tutup].firstMatch.tap()
        XCTAssertTrue(pair.waitForExistence(timeout: 10), nama)
        sleep(1)
        knob.tap()
        XCTAssertTrue(pair.waitForNonExistence(timeout: 10), nama)
        app.swipeUp()
        XCTAssertTrue(app.staticTexts[catatan].firstMatch.waitForExistence(timeout: 10), nama)
        sleep(1)
        try potret("\(nama)-catatan")
        app.terminate()
    }

    /// Simulator berbagi berkas dengan Mac-nya, jadi workflow bisa mengambil gambarnya dari sini.
    private func potret(_ nama: String) throws {
        try XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: "/tmp/bahasa-\(nama).png"))
    }
}
