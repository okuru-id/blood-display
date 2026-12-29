import SwiftUI

@main
struct IpadDisplayApp: App {
    @StateObject private var log = AppLog()
    @StateObject private var panel = PanelInfo()

    var body: some Scene {
        WindowGroup {
            HomeView()
                .environmentObject(log)
                .environmentObject(panel)
        }
    }
}
