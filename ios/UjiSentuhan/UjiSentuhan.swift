import XCTest

/// Menyentuh layar sungguhan di simulator. `uji/uji_sentuhan.py` berperan sebagai laptop dan memeriksa
/// pesan yang sampai. Jeda di antara isyarat dipakai skrip itu untuk memisahkannya.
final class UjiSentuhan: XCTestCase {
    func testIsyarat() throws {
        continueAfterFailure = true
        let app = XCUIApplication()
        app.launch()
        // Judul halaman utama hilang begitu layar laptop tampil.
        let home = app.staticTexts["iPad Display"].firstMatch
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
        point(0.4, 0.4).press(forDuration: 3)
        sleep(1)
    }
}
