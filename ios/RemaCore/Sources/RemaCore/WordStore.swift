import Foundation

/// 앱과 WidgetKit 위젯이 공유하는 저장소(App Group UserDefaults) 및 서버 동기화.
public final class WordStore: @unchecked Sendable {
    public static let appGroupID = "group.app.rema.ios"
    public static let defaultServerURL = "https://rema.sarl"
    public static let defaultChurchID = "default"
    public static let appVersion = "0.7"

    private enum Keys {
        static let serverURL = "server_url"
        static let cardJSON = "card_json"
        static let amenPrefix = "amen_"
        static let churchID = "church_id"
        static let churchStatus = "church_status"
        static let amenSent = "amen_sent"
        static let amens = "amens"
        static let reminderTime = "reminder_time"
    }

    private let defaults: UserDefaults
    private let session: URLSession
    private let syncLock = NSLock()

    public init(
        defaults: UserDefaults = UserDefaults(suiteName: WordStore.appGroupID) ?? .standard,
        session: URLSession? = nil
    ) {
        self.defaults = defaults
        if let session {
            self.session = session
        } else {
            let config = URLSessionConfiguration.default
            config.timeoutIntervalForRequest = 10
            config.timeoutIntervalForResource = 15
            config.requestCachePolicy = .reloadIgnoringLocalCacheData
            self.session = URLSession(configuration: config)
        }
    }

    // MARK: - Server & Church

    public var serverURL: String {
        let saved = defaults.string(forKey: Keys.serverURL) ?? Self.defaultServerURL
        return saved.hasPrefix("https://") ? saved : Self.defaultServerURL
    }

    public func setServerURL(_ url: String) {
        let trimmed = url.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "/+$", with: "", options: .regularExpression)
        if trimmed.hasPrefix("https://") {
            defaults.set(trimmed, forKey: Keys.serverURL)
        }
    }

    public var churchID: String? {
        defaults.string(forKey: Keys.churchID)
    }

    public var churchStatus: String {
        defaults.string(forKey: Keys.churchStatus) ?? ""
    }

    public func setChurchStatus(_ status: String) {
        defaults.set(status, forKey: Keys.churchStatus)
    }

    public static func isValidChurchID(_ id: String) -> Bool {
        guard !id.isEmpty, id.count <= 64 else { return false }
        return id.range(of: #"^[\w-]+$"#, options: .regularExpression) != nil
    }

    /// 우리 교회를 저장한다. 교회가 바뀌면 기존 카드·아멘 캐시를 지운다.
    public func setChurch(id: String, status: String) {
        guard Self.isValidChurchID(id) else { return }
        let previous = defaults.string(forKey: Keys.churchID)
        defaults.set(id, forKey: Keys.churchID)
        defaults.set(status, forKey: Keys.churchStatus)
        if previous != id {
            defaults.removeObject(forKey: Keys.cardJSON)
            defaults.removeObject(forKey: Keys.amens)
            defaults.removeObject(forKey: Keys.amenSent)
        }
    }

    public static func isWaitingChurchStatus(_ status: String) -> Bool {
        status == "REQUESTED" || status == "HELD"
    }

    /// 앱 첫 화면 URL: 우리 교회 홈(`/c/{id}`), 아직 없으면 `/start`
    public var homeURL: URL {
        let path: String
        if let church = churchID, !church.isEmpty {
            let encoded = church.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? church
            path = "/c/\(encoded)"
        } else {
            path = "/start"
        }
        return URL(string: serverURL + path) ?? URL(string: Self.defaultServerURL + "/start")!
    }

    // MARK: - Reminder

    public var reminderTime: String {
        defaults.string(forKey: Keys.reminderTime) ?? ""
    }

    @discardableResult
    public func setReminderTime(_ time: String) -> Bool {
        if !time.isEmpty && ReminderSchedule.parseTime(time) == nil {
            return false
        }
        defaults.set(time, forKey: Keys.reminderTime)
        return true
    }

    // MARK: - Card Storage & Calculation

    public func saveCardData(_ data: Data) -> Bool {
        guard (try? JSONDecoder().decode(CurrentWordResponse.self, from: data)) != nil,
              let json = String(data: data, encoding: .utf8)
        else {
            return false
        }
        defaults.set(json, forKey: Keys.cardJSON)
        return true
    }

    public func savedResponse() -> CurrentWordResponse? {
        guard let json = defaults.string(forKey: Keys.cardJSON),
              let data = json.data(using: .utf8)
        else {
            return nil
        }
        return try? JSONDecoder().decode(CurrentWordResponse.self, from: data)
    }

    public func today(for date: Date = Date(), calendar: Calendar = WordStore.localCalendar) -> TodayWord? {
        guard let response = savedResponse() else { return nil }
        return Self.makeToday(
            from: response.card,
            date: date,
            calendar: calendar,
            amen: amenToday(for: date, calendar: calendar)
        )
    }

    public static func makeToday(
        from card: WordCard,
        date: Date = Date(),
        calendar: Calendar = WordStore.localCalendar,
        amen: Bool
    ) -> TodayWord? {
        let reference = card.scriptureReferences.first ?? ""
        let shortRef = BibleBooks.shortReference(reference)
        let weekday = calendar.component(.weekday, from: date) // 1 = Sun, 2 = Mon ... 7 = Sat

        if weekday == 1 {
            return TodayWord(
                bubble: "오늘은 주일이에요. 새 말씀을 기다려요!",
                keySentence: card.keySentence,
                subtitle: withReference(reference, label: "지난 한 주의 말씀"),
                dayLabel: "주일",
                shortReference: shortRef,
                amen: amen,
                isSunday: true
            )
        }

        guard !card.dailyMeditations.isEmpty else { return nil }
        let index = min(max(weekday - 2, 0), card.dailyMeditations.count - 1)
        let meditation = card.dailyMeditations[index]
        let dayLabel = meditation.day + "요일 묵상"
        return TodayWord(
            bubble: meditation.displayConfession,
            keySentence: card.keySentence,
            subtitle: withReference(reference, label: dayLabel),
            dayLabel: dayLabel,
            shortReference: shortRef,
            amen: amen,
            isSunday: false
        )
    }

    private static func withReference(_ reference: String, label: String) -> String {
        reference.isEmpty ? label : "\(reference) · \(label)"
    }

    // MARK: - Amen State

    public static var localCalendar: Calendar {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = .current
        return cal
    }

    public static func dateKey(for date: Date = Date(), calendar: Calendar = WordStore.localCalendar) -> String {
        let comps = calendar.dateComponents([.year, .month, .day], from: date)
        let y = comps.year ?? 2000
        let m = comps.month ?? 1
        let d = comps.day ?? 1
        return String(format: "%04d-%02d-%02d", y, m, d)
    }

    public func amenToday(for date: Date = Date(), calendar: Calendar = WordStore.localCalendar) -> Bool {
        defaults.bool(forKey: Keys.amenPrefix + Self.dateKey(for: date, calendar: calendar))
    }

    @discardableResult
    public func toggleAmen(for date: Date = Date(), calendar: Calendar = WordStore.localCalendar) -> Bool {
        let key = Keys.amenPrefix + Self.dateKey(for: date, calendar: calendar)
        let next = !defaults.bool(forKey: key)
        defaults.set(next, forKey: key)
        return next
    }

    /// 오늘 우리 교회 아멘 수. 오늘 받은 적이 없으면 -1.
    public func amenCount(for date: Date = Date(), calendar: Calendar = WordStore.localCalendar) -> Int {
        guard let saved = defaults.string(forKey: Keys.amens) else { return -1 }
        let parts = saved.split(separator: " ")
        guard parts.count == 2,
              String(parts[0]) == Self.dateKey(for: date, calendar: calendar),
              let count = Int(parts[1])
        else {
            return -1
        }
        return count
    }

    /// 화면 표시용 아멘 수. 못 올라간 내 아멘도 최소 1로 반영한다.
    public func displayedAmenCount(for date: Date = Date(), calendar: Calendar = WordStore.localCalendar) -> Int {
        let known = amenCount(for: date, calendar: calendar)
        if known < 0 { return -1 }
        return max(known, amenToday(for: date, calendar: calendar) ? 1 : 0)
    }

    public static func amenSentence(count: Int) -> String {
        count > 0
            ? "오늘 우리 교회 \(count)명이 아멘했어요"
            : "오늘 우리 교회 첫 아멘을 남겨 주세요"
    }

    // MARK: - Network Sync

    public func fetchChurchStatus() async -> String? {
        guard let church = churchID, !church.isEmpty else { return nil }
        let encoded = church.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? church
        guard let data = await request(method: "GET", path: "/api/churches/\(encoded)"),
              let parsed = try? JSONDecoder().decode(ChurchStatusResponse.self, from: data)
        else {
            return nil
        }
        return parsed.status
    }

    /// 서버에서 우리 교회 최신 카드를 받아 저장한다. 성공 시 true.
    @discardableResult
    public func refreshCard() async -> Bool {
        guard let church = churchID, !church.isEmpty else { return false }
        let encoded = church.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? church
        guard let data = await request(method: "GET", path: "/api/churches/\(encoded)/current") else {
            return false
        }
        return saveCardData(data)
    }

    /// 내 아멘을 서버에 맞추고(+1/-1) 오늘 아멘 수를 받아 저장한다. 성공 시 true.
    @discardableResult
    public func syncAmens(for date: Date = Date(), calendar: Calendar = WordStore.localCalendar) async -> Bool {
        guard let church = churchID, !church.isEmpty else { return false }
        let today = Self.dateKey(for: date, calendar: calendar)
        let encoded = church.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? church
        let path = "/api/churches/\(encoded)/amens"

        let (mine, sent): (Bool, Bool) = syncLock.withLock {
            let m = amenToday(for: date, calendar: calendar)
            let s = defaults.string(forKey: Keys.amenSent) == today
            return (m, s)
        }

        let method = (mine == sent) ? "GET" : (mine ? "POST" : "DELETE")
        guard let data = await request(method: method, path: path),
              let parsed = try? JSONDecoder().decode(AmenCountResponse.self, from: data)
        else {
            return false
        }

        syncLock.withLock {
            defaults.set("\(today) \(parsed.count)", forKey: Keys.amens)
            if mine != sent {
                defaults.set(mine ? today : "", forKey: Keys.amenSent)
            }
        }
        return true
    }

    private func request(method: String, path: String) async -> Data? {
        guard let url = URL(string: serverURL + path) else { return nil }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.cachePolicy = .reloadIgnoringLocalCacheData
        do {
            let (data, response) = try await session.data(for: req)
            guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
                return nil
            }
            return data
        } catch {
            return nil
        }
    }
}
