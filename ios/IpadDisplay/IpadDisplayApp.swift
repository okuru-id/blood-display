import SwiftUI

@main
struct IpadDisplayApp: App {
    @StateObject private var log: AppLog
    @StateObject private var panel = PanelInfo()
    @StateObject private var stream: StreamModel

    init() {
        let log = AppLog()
        _log = StateObject(wrappedValue: log)
        _stream = StateObject(wrappedValue: StreamModel(log: log))
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(log)
                .environmentObject(panel)
                .environmentObject(stream)
        }
    }
}
