import Foundation
import XCTest
@testable import RemaCore

final class WordStoreTests: XCTestCase {

    private var defaults: UserDefaults!
    private var suiteName: String!

    override func setUp() {
        super.setUp()
        suiteName = "app.rema.tests.\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suiteName)!
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: suiteName)
        defaults = nil
        super.tearDown()
    }

    func testShortReferenceCoversKnownAndUnknownBooks() {
        XCTAssertEqual(BibleBooks.shortReference("베드로전서 3:16-22"), "벧전 3:16-22")
        XCTAssertEqual(BibleBooks.shortReference("요한복음 14:6"), "요 14:6")
        XCTAssertEqual(BibleBooks.shortReference("고린도전서 13:4-7"), "고전 13:4-7")
        XCTAssertEqual(BibleBooks.shortReference("알수없는책 1:1"), "알수없는책 1:1")
        XCTAssertEqual(BibleBooks.shortReference("시편"), "시편")
    }

    func testSetChurchClearsPreviousCardWhenChurchChanges() throws {
        let store = WordStore(defaults: defaults)
        store.setChurch(id: "UC_CHURCH_A", status: "APPROVED")
        XCTAssertEqual(store.homeURL.absoluteString, "https://rema.sarl/c/UC_CHURCH_A")

        let data = try XCTUnwrap(sampleCardJSON.data(using: .utf8))
        XCTAssertTrue(store.saveCardData(data))
        XCTAssertNotNil(store.savedResponse())

        // 같은 교회 상태 변경 시 카드는 유지된다
        store.setChurch(id: "UC_CHURCH_A", status: "STOPPED")
        XCTAssertNotNil(store.savedResponse())

        // 다른 교회로 바꾸면 이전 카드는 지운다
        store.setChurch(id: "UC_CHURCH_B", status: "REQUESTED")
        XCTAssertNil(store.savedResponse())
        XCTAssertEqual(store.homeURL.absoluteString, "https://rema.sarl/c/UC_CHURCH_B")
    }

    func testTodayWordForMondayAndSunday() throws {
        let store = WordStore(defaults: defaults)
        let data = try XCTUnwrap(sampleCardJSON.data(using: .utf8))
        XCTAssertTrue(store.saveCardData(data))

        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "Asia/Seoul")!

        // 2026-11-30 = 월요일
        let monday = cal.date(from: DateComponents(year: 2026, month: 11, day: 30, hour: 9))!
        let monWord = try XCTUnwrap(store.today(for: monday, calendar: cal))
        XCTAssertEqual(monWord.bubble, "나는 예수님만이 구원에 이르는 유일한 길이심을 믿습니다.")
        XCTAssertEqual(monWord.dayLabel, "월요일 묵상")
        XCTAssertEqual(monWord.subtitle, "요한복음 14:6 · 월요일 묵상")
        XCTAssertEqual(monWord.shortReference, "요 14:6")
        XCTAssertFalse(monWord.isSunday)
        XCTAssertFalse(monWord.amen)

        XCTAssertTrue(store.toggleAmen(for: monday, calendar: cal))
        XCTAssertTrue(store.today(for: monday, calendar: cal)?.amen == true)

        // 2026-12-06 = 주일
        let sunday = cal.date(from: DateComponents(year: 2026, month: 12, day: 6, hour: 9))!
        let sunWord = try XCTUnwrap(store.today(for: sunday, calendar: cal))
        XCTAssertEqual(sunWord.bubble, "오늘은 주일이에요. 새 말씀을 기다려요!")
        XCTAssertEqual(sunWord.dayLabel, "주일")
        XCTAssertEqual(sunWord.subtitle, "요한복음 14:6 · 지난 한 주의 말씀")
        XCTAssertTrue(sunWord.isSunday)
    }

    func testReminderScheduleSkipsSundayAndPastTimes() throws {
        XCTAssertEqual(ReminderSchedule.parseTime("07:30"), ReminderSchedule.TimeOfDay(hour: 7, minute: 30))
        XCTAssertNil(ReminderSchedule.parseTime("24:00"))
        XCTAssertNil(ReminderSchedule.parseTime("7:30"))
        XCTAssertNil(ReminderSchedule.parseTime("invalid"))

        let decoded = try JSONDecoder().decode(CurrentWordResponse.self, from: Data(sampleCardJSON.utf8))
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "Asia/Seoul")!

        // 2026-11-30 (월) 08:00에 07:00 알림을 설정하면 오늘은 지나갔으므로 화~토 5건만 예약 (일요일 제외)
        let now = cal.date(from: DateComponents(year: 2026, month: 11, day: 30, hour: 8, minute: 0))!
        let items = ReminderSchedule.upcomingItems(
            time: ReminderSchedule.TimeOfDay(hour: 7, minute: 0),
            card: decoded.card,
            from: now,
            calendar: cal
        )
        XCTAssertEqual(items.count, 5)
        XCTAssertEqual(items.first?.identifier, "rema.morning.2026-12-01")
        XCTAssertEqual(items.last?.identifier, "rema.morning.2026-12-05")
        XCTAssertFalse(items.contains { $0.identifier == "rema.morning.2026-12-06" })
    }

    func testAmenSentence() {
        XCTAssertEqual(WordStore.amenSentence(count: 0), "오늘 우리 교회 첫 아멘을 남겨 주세요")
        XCTAssertEqual(WordStore.amenSentence(count: 12), "오늘 우리 교회 12명이 아멘했어요")
    }

    private let sampleCardJSON = """
    {
      "sermonId": "2806445f",
      "createdAt": "2026-11-30T00:23:18+09:00",
      "source": "유튜브 · 예시교회",
      "card": {
        "sermonTitle": "왜 한길인가",
        "scriptureReferences": ["요한복음 14:6"],
        "keyVerse": "내가 곧 길이요 진리요 생명이니",
        "keySentence": "예수님만이 구원에 이르는 유일한 길입니다",
        "dailyMeditations": [
          { "day": "월", "confession": "나는 예수님만이 구원에 이르는 유일한 길이심을 믿습니다.", "action": "감사 기도하기" },
          { "day": "화", "confession": "화요일 고백", "action": "실천" },
          { "day": "수", "confession": "수요일 고백", "action": "실천" },
          { "day": "목", "confession": "목요일 고백", "action": "실천" },
          { "day": "금", "confession": "금요일 고백", "action": "실천" },
          { "day": "토", "confession": "토요일 고백", "action": "실천" }
        ]
      }
    }
    """
}
