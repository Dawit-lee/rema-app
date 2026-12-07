import RemaCore
import SwiftUI
import UIKit

/// 오늘의 말씀 카드를 위젯 큰 화면과 동일한 PNG 이미지(가로 1080px)로 렌더링해 공유 항목을 만든다.
@MainActor
enum CardShareRenderer {
    static let installURL = "https://rema.sarl/app"

    struct Payload: Identifiable {
        let id = UUID()
        let items: [Any]
    }

    static func makePayload(store: WordStore) -> Payload? {
        guard let today = store.today() else { return nil }
        let cardView = RemaShareCardView(today: today)

        let renderer = ImageRenderer(content: cardView)
        renderer.scale = 3.0 // 360pt * 3 = 1080px

        let text = "\(today.bubble)\n\n\(today.keySentence)\n\n레마 · 이번 주 말씀 위젯 \(installURL)"
        var items: [Any] = []
        if let image = renderer.uiImage {
            items.append(image)
        }
        items.append(text)
        return Payload(items: items)
    }
}
