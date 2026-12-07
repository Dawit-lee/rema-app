import Foundation
import RemaCore
import WebKit

/// `window.RemaApp` 브리지.
/// 웹(`fragments.html`, `home.html`, `start.html`, `church-status.html`)이 안드로이드와 똑같이
/// 동기 API(`churchId()`, `amenToday()`, `toggleAmen()`, `reminderTime()`, `setReminder()`, `hasWidget()`, `pinWidget()`, `appVersion()`)를
/// 호출할 수 있도록 문서 시작 시점에 호환 레이어를 주입하고, 네이티브 동작은 `WKScriptMessageHandler`로 넘긴다.
@MainActor
final class WebBridge: NSObject, WKScriptMessageHandler {
    static let handlerName = "remaBridge"

    struct BridgeState {
        var churchID: String
        var hasWidget: Bool
        var amenToday: Bool
        var reminderTime: String
        var notificationAuthorized: Bool
        var appVersion: String
    }

    weak var webView: WKWebView?
    private let onAction: @MainActor (Action) -> Void

    enum Action {
        case pinWidget
        case refresh
        case setChurch(id: String, status: String)
        case setTab(String)
        case toggleAmen
        case shareToday
        case setReminder(time: String, needsPermission: Bool)
    }

    init(onAction: @escaping @MainActor (Action) -> Void) {
        self.onAction = onAction
        super.init()
    }

    static func makeUserScript(state: BridgeState) -> WKUserScript {
        let source = """
        (function () {
          if (window.RemaApp) return;
          window.__remaState = {
            churchId: \(jsString(state.churchID)),
            hasWidget: \(state.hasWidget ? "true" : "false"),
            amenToday: \(state.amenToday ? "true" : "false"),
            reminderTime: \(jsString(state.reminderTime)),
            notificationAuthorized: \(state.notificationAuthorized ? "true" : "false"),
            appVersion: \(jsString(state.appVersion))
          };
          function post(payload) {
            if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.\(handlerName)) {
              window.webkit.messageHandlers.\(handlerName).postMessage(payload);
            }
          }
          window.RemaApp = {
            hasWidget: function () { return !!window.__remaState.hasWidget; },
            pinWidget: function () {
              post({ action: "pinWidget" });
              return true;
            },
            appVersion: function () { return window.__remaState.appVersion; },
            refresh: function () { post({ action: "refresh" }); },
            churchId: function () { return window.__remaState.churchId || ""; },
            setChurch: function (id, status) {
              if (!id || !/^[\\w-]{1,64}$/.test(id)) return;
              window.__remaState.churchId = id;
              post({ action: "setChurch", id: id, status: status || "" });
            },
            setTab: function (tab) {
              post({ action: "setTab", tab: tab || "" });
            },
            amenToday: function () { return !!window.__remaState.amenToday; },
            toggleAmen: function () {
              var next = !window.__remaState.amenToday;
              window.__remaState.amenToday = next;
              post({ action: "toggleAmen" });
              return next;
            },
            shareToday: function () { post({ action: "shareToday" }); },
            reminderTime: function () { return window.__remaState.reminderTime || ""; },
            setReminder: function (time) {
              time = time || "";
              if (time === "") {
                window.__remaState.reminderTime = "";
                post({ action: "setReminder", time: "", needsPermission: false });
                return "ok";
              }
              if (!/^([01]\\d|2[0-3]):[0-5]\\d$/.test(time)) {
                return "invalid";
              }
              if (!window.__remaState.notificationAuthorized) {
                post({ action: "setReminder", time: time, needsPermission: true });
                return "asking";
              }
              window.__remaState.reminderTime = time;
              post({ action: "setReminder", time: time, needsPermission: false });
              return "ok";
            }
          };
        })();
        """
        return WKUserScript(source: source, injectionTime: .atDocumentStart, forMainFrameOnly: true)
    }

    func syncState(_ state: BridgeState, triggerVisibilityRefresh: Bool = false) {
        guard let webView else { return }
        let js = """
        if (window.__remaState) {
          window.__remaState.churchId = \(Self.jsString(state.churchID));
          window.__remaState.hasWidget = \(state.hasWidget ? "true" : "false");
          window.__remaState.amenToday = \(state.amenToday ? "true" : "false");
          window.__remaState.reminderTime = \(Self.jsString(state.reminderTime));
          window.__remaState.notificationAuthorized = \(state.notificationAuthorized ? "true" : "false");
          \(triggerVisibilityRefresh ? "document.dispatchEvent(new Event('visibilitychange'));" : "")
        }
        """
        webView.evaluateJavaScript(js, completionHandler: nil)
    }

    func notifyReminderPermissionResult(granted: Bool, reminderTime: String) {
        guard let webView else { return }
        let js = """
        if (window.__remaState) {
          window.__remaState.notificationAuthorized = \(granted ? "true" : "false");
          window.__remaState.reminderTime = \(Self.jsString(reminderTime));
        }
        if (window.remaReminderChanged) { window.remaReminderChanged(\(granted ? "true" : "false")); }
        """
        webView.evaluateJavaScript(js, completionHandler: nil)
    }

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let body = message.body as? [String: Any],
              let actionName = body["action"] as? String
        else {
            return
        }
        switch actionName {
        case "pinWidget":
            onAction(.pinWidget)
        case "refresh":
            onAction(.refresh)
        case "setChurch":
            if let id = body["id"] as? String {
                let status = body["status"] as? String ?? ""
                onAction(.setChurch(id: id, status: status))
            }
        case "setTab":
            let tab = body["tab"] as? String ?? ""
            onAction(.setTab(tab))
        case "toggleAmen":
            onAction(.toggleAmen)
        case "shareToday":
            onAction(.shareToday)
        case "setReminder":
            let time = body["time"] as? String ?? ""
            let needsPermission = body["needsPermission"] as? Bool ?? false
            onAction(.setReminder(time: time, needsPermission: needsPermission))
        default:
            break
        }
    }

    private static func jsString(_ value: String) -> String {
        let escaped = value
            .replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: "\"", with: "\\\"")
            .replacingOccurrences(of: "\n", with: "\\n")
            .replacingOccurrences(of: "\r", with: "\\r")
        return "\"\(escaped)\""
    }
}
