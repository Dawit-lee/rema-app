import Foundation
import RemaCore
import UserNotifications

/// 매일 아침 알림(월~토, 주일 제외)과 알림 권한을 관리한다.
final class ReminderManager: Sendable {
    static let shared = ReminderManager()

    private var center: UNUserNotificationCenter { .current() }
    private let morningPrefix = "rema.morning."

    private init() {}

    func isAuthorized() async -> Bool {
        let settings = await center.notificationSettings()
        switch settings.authorizationStatus {
        case .authorized, .provisional, .ephemeral:
            return true
        default:
            return false
        }
    }

    func requestAuthorization() async -> Bool {
        do {
            return try await center.requestAuthorization(options: [.alert, .sound, .badge])
        } catch {
            return false
        }
    }

    /// 저장된 시각과 이번 주 카드로 앞으로 7일치(주일 제외) 아침 알림을 다시 예약한다.
    func reschedule(store: WordStore) async {
        let pending = await center.pendingNotificationRequests()
        let morningIDs = pending.map(\.identifier).filter { $0.hasPrefix(morningPrefix) }
        if !morningIDs.isEmpty {
            center.removePendingNotificationRequests(withIdentifiers: morningIDs)
        }

        let timeText = store.reminderTime
        guard !timeText.isEmpty,
              let timeOfDay = ReminderSchedule.parseTime(timeText),
              await isAuthorized()
        else {
            return
        }

        let card = store.savedResponse()?.card
        let items = ReminderSchedule.upcomingItems(time: timeOfDay, card: card)
        for item in items {
            let content = UNMutableNotificationContent()
            content.title = item.title
            content.body = item.body
            content.sound = .default

            let trigger = UNCalendarNotificationTrigger(dateMatching: item.dateComponents, repeats: false)
            let request = UNNotificationRequest(identifier: item.identifier, content: content, trigger: trigger)
            try? await center.add(request)
        }
    }

    /// 우리 교회 승인이 완료됐을 때 한 번 보내는 로컬 알림.
    func notifyChurchApproved() async {
        guard await isAuthorized() else { return }
        let content = UNMutableNotificationContent()
        content.title = "우리 교회 레마가 열렸어요"
        content.body = "이번 주 말씀을 확인해 보세요. 홈 화면 위젯도 놓을 수 있어요."
        content.sound = .default

        let request = UNNotificationRequest(
            identifier: "rema.church.approved",
            content: content,
            trigger: UNTimeIntervalNotificationTrigger(timeInterval: 1, repeats: false)
        )
        try? await center.add(request)
    }
}
