import AppIntents
import RemaCore
import WidgetKit

/// iOS 17 이상에서 홈 화면 위젯의 기도손을 누르면 앱을 열지 않고 바로 오늘 아멘을 토글한다.
@available(iOS 17.0, *)
struct ToggleAmenIntent: AppIntent {
    static var title: LocalizedStringResource = "오늘 아멘"
    static var description = IntentDescription("오늘의 말씀에 아멘을 남기거나 취소합니다.")

    func perform() async throws -> some IntentResult {
        let store = WordStore()
        _ = store.toggleAmen()
        _ = await store.syncAmens()
        WidgetCenter.shared.reloadAllTimelines()
        return .result()
    }
}
