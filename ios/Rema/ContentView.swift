import RemaCore
import SwiftUI
import UIKit
import WebKit
import WidgetKit

@MainActor
final class RemaViewModel: ObservableObject {
    let store = WordStore()

    @Published var isLoading = true
    @Published var isOffline = false
    @Published var showWidgetGuide = false
    @Published var sharePayload: CardShareRenderer.Payload?
    @Published var toastMessage: String?
    @Published var debugServerURL: String

    private(set) var hasWidget = false
    private(set) var notificationAuthorized = false
    private var loadedStatus: String?
    private var bridge: WebBridge?
    weak var webView: WKWebView?

    init() {
        self.debugServerURL = WordStore().serverURL
    }

    func makeBridge() -> WebBridge {
        if let bridge { return bridge }
        let created = WebBridge { [weak self] action in
            self?.handleBridgeAction(action)
        }
        self.bridge = created
        return created
    }

    func currentBridgeState() -> WebBridge.BridgeState {
        WebBridge.BridgeState(
            churchID: store.churchID ?? "",
            hasWidget: hasWidget,
            amenToday: store.amenToday(),
            reminderTime: store.reminderTime,
            notificationAuthorized: notificationAuthorized,
            appVersion: WordStore.appVersion
        )
    }

    func loadHome() {
        loadedStatus = store.churchStatus
        isOffline = false
        isLoading = true
        let request = URLRequest(url: store.homeURL, cachePolicy: .useProtocolCachePolicy, timeoutInterval: 15)
        webView?.load(request)
    }

    func retryFromOffline() {
        #if DEBUG
        let trimmed = debugServerURL.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("https://") {
            store.setServerURL(trimmed)
        }
        #endif
        loadHome()
    }

    func handleBecomeActive() {
        Task {
            await refreshNativeStates(triggerWebRefresh: true)
            _ = await store.refreshCard()
            _ = await store.syncAmens()
            await ReminderManager.shared.reschedule(store: store)
            WidgetCenter.shared.reloadAllTimelines()

            if let loadedStatus, loadedStatus != store.churchStatus {
                loadHome()
            } else if WordStore.isWaitingChurchStatus(store.churchStatus) {
                let approved = await ChurchCheckManager.shared.checkAndNotifyIfApproved(
                    store: store,
                    sendNotification: false
                )
                if approved {
                    loadHome()
                }
            }
            ChurchCheckManager.shared.scheduleIfWaiting(store: store)
        }
    }

    func handleDeepLink(_ url: URL) {
        guard url.scheme == "rema" else { return }
        if url.host == "amen" {
            // iOS 16 위젯 기도손 탭으로 들어온 경우: 오늘 아멘 토글 후 동기화
            _ = store.toggleAmen()
            WidgetCenter.shared.reloadAllTimelines()
            bridge?.syncState(currentBridgeState(), triggerVisibilityRefresh: true)
            Task {
                if await store.syncAmens() {
                    WidgetCenter.shared.reloadAllTimelines()
                    bridge?.syncState(currentBridgeState(), triggerVisibilityRefresh: true)
                }
            }
        }
    }

    func refreshNativeStates(triggerWebRefresh: Bool) async {
        notificationAuthorized = await ReminderManager.shared.isAuthorized()
        hasWidget = await Self.checkHasRemaWidget()
        bridge?.syncState(currentBridgeState(), triggerVisibilityRefresh: triggerWebRefresh)
    }

    private static func checkHasRemaWidget() async -> Bool {
        await withCheckedContinuation { continuation in
            WidgetCenter.shared.getCurrentConfigurations { result in
                switch result {
                case .success(let infos):
                    continuation.resume(returning: !infos.isEmpty)
                case .failure:
                    continuation.resume(returning: false)
                }
            }
        }
    }

    private func handleBridgeAction(_ action: WebBridge.Action) {
        switch action {
        case .pinWidget:
            showWidgetGuide = true

        case .refresh:
            Task {
                _ = await store.refreshCard()
                _ = await store.syncAmens()
                WidgetCenter.shared.reloadAllTimelines()
                await refreshNativeStates(triggerWebRefresh: false)
            }
            webView?.reload()

        case .setChurch(let id, let status):
            store.setChurch(id: id, status: status)
            loadedStatus = store.churchStatus
            ChurchCheckManager.shared.scheduleIfWaiting(store: store)
            Task {
                _ = await store.refreshCard()
                _ = await store.syncAmens()
                WidgetCenter.shared.reloadAllTimelines()
                if WordStore.isWaitingChurchStatus(status) {
                    let granted = await ReminderManager.shared.requestAuthorization()
                    notificationAuthorized = granted
                    bridge?.syncState(currentBridgeState())
                }
            }

        case .setTab:
            break

        case .toggleAmen:
            _ = store.toggleAmen()
            WidgetCenter.shared.reloadAllTimelines()
            Task {
                if await store.syncAmens() {
                    WidgetCenter.shared.reloadAllTimelines()
                }
            }

        case .shareToday:
            if let payload = CardShareRenderer.makePayload(store: store) {
                sharePayload = payload
            } else {
                showToast("아직 받은 말씀이 없어요")
            }

        case .setReminder(let time, let needsPermission):
            if needsPermission {
                Task {
                    let granted = await ReminderManager.shared.requestAuthorization()
                    notificationAuthorized = granted
                    let finalTime = granted ? time : ""
                    store.setReminderTime(finalTime)
                    await ReminderManager.shared.reschedule(store: store)
                    bridge?.notifyReminderPermissionResult(granted: granted, reminderTime: finalTime)
                }
            } else {
                store.setReminderTime(time)
                Task {
                    await ReminderManager.shared.reschedule(store: store)
                }
            }
        }
    }

    private func showToast(_ message: String) {
        toastMessage = message
        Task {
            try? await Task.sleep(nanoseconds: 2_200_000_000)
            if toastMessage == message {
                toastMessage = nil
            }
        }
    }
}

struct ContentView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.scenePhase) private var scenePhase
    @ObservedObject var viewModel: RemaViewModel

    var body: some View {
        let palette = RemaPalette.forScheme(colorScheme)
        ZStack {
            palette.paper.ignoresSafeArea()

            RemaWebView(viewModel: viewModel)
                .opacity(viewModel.isOffline ? 0 : 1)

            if viewModel.isLoading && !viewModel.isOffline {
                loadingOverlay(palette: palette)
            }

            if viewModel.isOffline {
                offlineView(palette: palette)
            }

            if let toast = viewModel.toastMessage {
                VStack {
                    Spacer()
                    Text(toast)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(Color.black.opacity(0.78), in: Capsule())
                        .padding(.bottom, 32)
                }
                .transition(.opacity)
            }
        }
        .sheet(isPresented: $viewModel.showWidgetGuide) {
            WidgetGuideSheet()
        }
        .sheet(item: $viewModel.sharePayload) { payload in
            ActivityShareSheet(items: payload.items)
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active {
                viewModel.handleBecomeActive()
            }
        }
        .onAppear {
            viewModel.handleBecomeActive()
        }
    }

    private func loadingOverlay(palette: RemaPalette) -> some View {
        VStack(spacing: 20) {
            RemaIllustrationView()
                .frame(width: 120, height: 90)
            ProgressView()
                .tint(palette.accent)
                .scaleEffect(1.1)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(palette.paper.ignoresSafeArea())
        .accessibilityLabel("말씀을 불러오는 중")
    }

    private func offlineView(palette: RemaPalette) -> some View {
        VStack(spacing: 0) {
            RemaIllustrationView()
                .frame(width: 132, height: 99)

            Text("인터넷에 연결되지 않았어요")
                .font(.title3.weight(.bold))
                .foregroundStyle(palette.ink)
                .padding(.top, 20)

            Text("연결을 확인하고 다시 시도해 주세요.\n위젯은 저장된 말씀으로 계속 보여요.")
                .font(.subheadline)
                .foregroundStyle(palette.inkSoft)
                .multilineTextAlignment(.center)
                .lineSpacing(4)
                .padding(.top, 8)

            #if DEBUG
            TextField("https://rema.sarl", text: $viewModel.debugServerURL)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .keyboardType(.URL)
                .padding(12)
                .background(palette.bubble, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .padding(.top, 20)
            #endif

            Button(action: viewModel.retryFromOffline) {
                Text("다시 시도")
                    .font(.headline)
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity)
                    .frame(height: 52)
                    .background(palette.accent, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
            .padding(.top, 28)
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(palette.paper.ignoresSafeArea())
    }
}

/// iOS 홈 화면 위젯 추가 방법 안내 시트(iOS는 앱에서 위젯 자동 고정이 불가하므로 직접 안내).
private struct WidgetGuideSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let palette = RemaPalette.forScheme(colorScheme)
        NavigationStack {
            VStack(alignment: .leading, spacing: 20) {
                HStack {
                    Spacer()
                    RemaIllustrationView()
                        .frame(width: 120, height: 90)
                    Spacer()
                }
                .padding(.top, 8)

                Text("아이폰 홈 화면에 레마 위젯 놓기")
                    .font(.title3.weight(.bold))
                    .foregroundStyle(palette.ink)

                VStack(alignment: .leading, spacing: 14) {
                    guideRow(number: "1", text: "홈 화면의 빈 곳을 1~2초 길게 눌러 주세요.")
                    guideRow(number: "2", text: "왼쪽 위 '+' 또는 '편집 → 위젯 추가'를 눌러 주세요.")
                    guideRow(number: "3", text: "'레마'를 검색하고 원하는 크기(작은·가로·큰)를 골라 추가해 주세요.")
                }

                Text("위젯은 매일 자정이 지나면 오늘의 고백으로 자동 변경돼요.")
                    .font(.footnote)
                    .foregroundStyle(palette.inkSoft)

                Spacer()

                Button {
                    dismiss()
                } label: {
                    Text("확인했어요")
                        .font(.headline)
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity)
                        .frame(height: 50)
                        .background(palette.accent, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
            }
            .padding(24)
            .background(palette.paper.ignoresSafeArea())
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("닫기") { dismiss() }
                        .foregroundStyle(palette.accent)
                }
            }
        }
    }

    private func guideRow(number: String, text: String) -> some View {
        let palette = RemaPalette.forScheme(colorScheme)
        return HStack(alignment: .top, spacing: 12) {
            Text(number)
                .font(.caption.weight(.bold))
                .foregroundStyle(.white)
                .frame(width: 24, height: 24)
                .background(palette.accent, in: Circle())
            Text(text)
                .font(.body)
                .foregroundStyle(palette.ink)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

private struct ActivityShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}

private struct RemaWebView: UIViewRepresentable {
    @ObservedObject var viewModel: RemaViewModel

    func makeCoordinator() -> Coordinator {
        Coordinator(viewModel: viewModel)
    }

    func makeUIView(context: Context) -> WKWebView {
        let contentController = WKUserContentController()
        let bridge = viewModel.makeBridge()
        contentController.add(bridge, name: WebBridge.handlerName)
        contentController.addUserScript(WebBridge.makeUserScript(state: viewModel.currentBridgeState()))

        let config = WKWebViewConfiguration()
        config.userContentController = contentController
        config.allowsInlineMediaPlayback = true

        let webView = WKWebView(frame: .zero, configuration: config)
        webView.navigationDelegate = context.coordinator
        webView.allowsBackForwardNavigationGestures = true
        webView.isOpaque = false
        webView.backgroundColor = .clear
        webView.scrollView.backgroundColor = .clear
        // 웹 자체의 당겨서 새로고침과 겹치지 않게 바운스를 끈다
        webView.scrollView.bounces = false

        bridge.webView = webView
        viewModel.webView = webView
        viewModel.loadHome()
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}

    final class Coordinator: NSObject, WKNavigationDelegate {
        let viewModel: RemaViewModel

        init(viewModel: RemaViewModel) {
            self.viewModel = viewModel
        }

        func webView(
            _ webView: WKWebView,
            decidePolicyFor navigationAction: WKNavigationAction,
            decisionHandler: @escaping (WKNavigationActionPolicy) -> Void
        ) {
            guard let url = navigationAction.request.url else {
                decisionHandler(.allow)
                return
            }
            if url.scheme == "mailto" || url.scheme == "tel" {
                UIApplication.shared.open(url)
                decisionHandler(.cancel)
                return
            }
            if let serverHost = URL(string: viewModel.store.serverURL)?.host,
               let targetHost = url.host,
               targetHost != serverHost,
               navigationAction.navigationType == .linkActivated {
                UIApplication.shared.open(url)
                decisionHandler(.cancel)
                return
            }
            decisionHandler(.allow)
        }

        func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
            viewModel.isLoading = false
            viewModel.isOffline = false
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            viewModel.isLoading = false
            viewModel.isOffline = false
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            let nsError = error as NSError
            if nsError.code == NSURLErrorCancelled { return }
            viewModel.isLoading = false
            viewModel.isOffline = true
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            let nsError = error as NSError
            if nsError.code == NSURLErrorCancelled { return }
            viewModel.isLoading = false
            viewModel.isOffline = true
        }
    }
}
