import RemaCore
import SwiftUI

@main
struct RemaApp: App {
    @StateObject private var viewModel = RemaViewModel()

    init() {
        ChurchCheckManager.shared.registerBackgroundTask()
    }

    var body: some Scene {
        WindowGroup {
            ContentView(viewModel: viewModel)
                .onOpenURL { url in
                    viewModel.handleDeepLink(url)
                }
        }
    }
}
