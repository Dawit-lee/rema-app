import Foundation

/// `/api/churches/{id}/current` 및 `/api/current` 응답 모델.
public struct CurrentWordResponse: Codable, Equatable, Sendable {
    public let sermonId: String?
    public let createdAt: String?
    public let source: String?
    public let card: WordCard

    public init(sermonId: String? = nil, createdAt: String? = nil, source: String? = nil, card: WordCard) {
        self.sermonId = sermonId
        self.createdAt = createdAt
        self.source = source
        self.card = card
    }
}

public struct WordCard: Codable, Equatable, Sendable {
    public let sermonTitle: String?
    public let scriptureReferences: [String]
    public let scriptureQuote: String?
    public let keyVerse: String?
    public let keySentence: String
    public let summary: [String]?
    public let application: String?
    public let dailyMeditations: [DailyMeditation]

    public init(
        sermonTitle: String? = nil,
        scriptureReferences: [String],
        scriptureQuote: String? = nil,
        keyVerse: String? = nil,
        keySentence: String,
        summary: [String]? = nil,
        application: String? = nil,
        dailyMeditations: [DailyMeditation]
    ) {
        self.sermonTitle = sermonTitle
        self.scriptureReferences = scriptureReferences
        self.scriptureQuote = scriptureQuote
        self.keyVerse = keyVerse
        self.keySentence = keySentence
        self.summary = summary
        self.application = application
        self.dailyMeditations = dailyMeditations
    }
}

public struct DailyMeditation: Codable, Equatable, Sendable {
    public let day: String
    public let confession: String?
    public let question: String?
    public let action: String?

    public init(day: String, confession: String? = nil, question: String? = nil, action: String? = nil) {
        self.day = day
        self.confession = confession
        self.question = question
        self.action = action
    }

    /// 예전 카드는 질문형(question), 지금은 확정형 고백(confession)
    public var displayConfession: String {
        if let confession, !confession.isEmpty {
            return confession
        }
        return question ?? ""
    }
}

/// 위젯 한 장에 필요한 오늘의 내용.
public struct TodayWord: Equatable, Sendable {
    public let bubble: String
    public let keySentence: String
    public let subtitle: String
    public let dayLabel: String
    public let shortReference: String
    public let amen: Bool
    public let isSunday: Bool

    public init(
        bubble: String,
        keySentence: String,
        subtitle: String,
        dayLabel: String,
        shortReference: String,
        amen: Bool,
        isSunday: Bool
    ) {
        self.bubble = bubble
        self.keySentence = keySentence
        self.subtitle = subtitle
        self.dayLabel = dayLabel
        self.shortReference = shortReference
        self.amen = amen
        self.isSunday = isSunday
    }
}

public struct ChurchStatusResponse: Codable, Equatable, Sendable {
    public let id: String?
    public let name: String?
    public let status: String
}

public struct AmenCountResponse: Codable, Equatable, Sendable {
    public let date: String?
    public let count: Int
}
