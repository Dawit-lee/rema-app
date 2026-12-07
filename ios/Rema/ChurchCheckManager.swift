import BackgroundTasks
import Foundation
import RemaCore
import WidgetKit

/// 우리 교회가 승인 전(REQUESTED/HELD)이면 포그라운드와 백그라운드에서 상태를 확인하고,
/// 승인되면 카드를 받아 위젯을 갱신하고 알림을 보낸다.
final class ChurchCheckManager: Sendable {
    static let shared = ChurchCheckManager()
    static let taskIdentifier = "app.rema.ios.church-check"

    private init() {}

    func registerBackgroundTask() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.taskIdentifier, using: nil) { task in
            guard let refreshTask = task as? BGAppRefreshTask else {
                task.setTaskCompleted(success: false)
                return
            }
            let work = Task {
                let store = WordStore()
                let approved = await self.checkAndNotifyIfApproved(store: store, sendNotification: true)
                self.scheduleIfWaiting(store: store)
                refreshTask.setTaskCompleted(success: approved || !WordStore.isWaitingChurchStatus(store.churchStatus))
            }
            refreshTask.expirationHandler = {
                work.cancel()
            }
        }
    }

    func scheduleIfWaiting(store: WordStore) {
        guard WordStore.isWaitingChurchStatus(store.churchStatus) else {
            BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: Self.taskIdentifier)
            return
        }
        let request = BGAppRefreshTaskRequest(identifier: Self.taskIdentifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 60 * 60 * 6)
        try? BGTaskScheduler.shared.submit(request)
    }

    /// 기다리던 교회가 방금 승인됐으면 true.
    @discardableResult
    func checkAndNotifyIfApproved(store: WordStore, sendNotification: Bool) async -> Bool {
        let before = store.churchStatus
        guard WordStore.isWaitingChurchStatus(before) else { return false }
        guard let now = await store.fetchChurchStatus(), now != before else { return false }
        store.setChurchStatus(now)
        guard now == "APPROVED" else { return false }

        _ = await store.refreshCard()
        _ = await store.syncAmens()
        await ReminderManager.shared.reschedule(store: store)
        WidgetCenter.shared.reloadAllTimelines()
        if sendNotification {
            await ReminderManager.shared.notifyChurchApproved()
        }
        return true
    }
}
