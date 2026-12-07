import Foundation

/// 매일 아침 알림(월~토, 주일 제외) 시각 파싱과 예약 항목 계산.
public enum ReminderSchedule {
    public struct TimeOfDay: Equatable, Sendable {
        public let hour: Int
        public let minute: Int

        public init(hour: Int, minute: Int) {
            self.hour = hour
            self.minute = minute
        }
    }

    public struct ScheduledItem: Equatable, Sendable {
        public let identifier: String
        public let dateComponents: DateComponents
        public let title: String
        public let body: String
    }

    /// "HH:mm" 문자열을 검증하고 시/분으로 바꾼다.
    public static func parseTime(_ text: String) -> TimeOfDay? {
        let parts = text.split(separator: ":", omittingEmptySubsequences: false)
        guard parts.count == 2,
              parts[0].count == 2, parts[1].count == 2,
              let hour = Int(parts[0]), let minute = Int(parts[1]),
              (0...23).contains(hour), (0...59).contains(minute)
        else {
            return nil
        }
        return TimeOfDay(hour: hour, minute: minute)
    }

    /// 앞으로 7일 중 주일을 제외한 요일별 알림 내용을 계산한다.
    /// iOS 로컬 알림은 백그라운드 실행 없이도 정한 시각에 울리므로, 저장된 카드로 요일별 알림을 미리 예약한다.
    public static func upcomingItems(
        time: TimeOfDay,
        card: WordCard?,
        from now: Date = Date(),
        calendar: Calendar = WordStore.localCalendar
    ) -> [ScheduledItem] {
        var items: [ScheduledItem] = []
        for offset in 0..<7 {
            guard let targetDay = calendar.date(byAdding: .day, value: offset, to: now) else { continue }
            var comps = calendar.dateComponents([.year, .month, .day], from: targetDay)
            comps.hour = time.hour
            comps.minute = time.minute
            guard let fireDate = calendar.date(from: comps), fireDate > now else { continue }

            let weekday = calendar.component(.weekday, from: fireDate)
            if weekday == 1 { continue } // 주일은 쉼

            let title: String
            let body: String
            if let card, let today = WordStore.makeToday(from: card, date: fireDate, calendar: calendar, amen: false) {
                title = today.subtitle
                body = "\(today.bubble)\n\(today.keySentence)"
            } else {
                title = "레마 · 오늘의 말씀"
                body = "오늘의 고백을 확인해 보세요."
            }

            items.append(ScheduledItem(
                identifier: "rema.morning.\(WordStore.dateKey(for: fireDate, calendar: calendar))",
                dateComponents: comps,
                title: title,
                body: body
            ))
        }
        return items
    }
}
