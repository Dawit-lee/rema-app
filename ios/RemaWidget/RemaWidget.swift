import AppIntents
import RemaCore
import SwiftUI
import WidgetKit

struct RemaWidgetEntry: TimelineEntry {
    let date: Date
    let today: TodayWord?
    let amenCount: Int
}

struct RemaWidgetProvider: TimelineProvider {
    func placeholder(in context: Context) -> RemaWidgetEntry {
        RemaWidgetEntry(
            date: Date(),
            today: TodayWord(
                bubble: "나는 예수님만이 구원에 이르는 유일한 길이심을 믿습니다.",
                keySentence: "예수님만이 구원에 이르는 유일한 길입니다",
                subtitle: "요한복음 14:6 · 월요일 묵상",
                dayLabel: "월요일 묵상",
                shortReference: "요 14:6",
                amen: false,
                isSunday: false
            ),
            amenCount: 12
        )
    }

    func getSnapshot(in context: Context, completion: @escaping (RemaWidgetEntry) -> Void) {
        let store = WordStore()
        if let today = store.today() {
            completion(RemaWidgetEntry(date: Date(), today: today, amenCount: store.displayedAmenCount()))
        } else {
            completion(placeholder(in: context))
        }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<RemaWidgetEntry>) -> Void) {
        Task {
            let store = WordStore()
            _ = await store.refreshCard()
            _ = await store.syncAmens()

            let now = Date()
            let cal = WordStore.localCalendar
            let currentEntry = RemaWidgetEntry(
                date: now,
                today: store.today(for: now, calendar: cal),
                amenCount: store.displayedAmenCount(for: now, calendar: cal)
            )

            var entries: [RemaWidgetEntry] = [currentEntry]

            // 자정 1분 뒤 엔트리를 미리 넣어 오프라인에서도 요일이 바뀌면 바로 오늘 고백으로 전환되게 한다
            let nextMidnight = cal.date(byAdding: .day, value: 1, to: cal.startOfDay(for: now))?
                .addingTimeInterval(60)
            if let nextMidnight {
                entries.append(RemaWidgetEntry(
                    date: nextMidnight,
                    today: store.today(for: nextMidnight, calendar: cal),
                    amenCount: -1
                ))
            }

            let thirtyMinutes = now.addingTimeInterval(30 * 60)
            let reloadDate = nextMidnight.map { min($0, thirtyMinutes) } ?? thirtyMinutes
            completion(Timeline(entries: entries, policy: .after(reloadDate)))
        }
    }
}

struct RemaHomeWidget: Widget {
    let kind: String = "RemaHomeWidget"

    var body: some WidgetConfiguration {
        let config = StaticConfiguration(kind: kind, provider: RemaWidgetProvider()) { entry in
            RemaWidgetEntryView(entry: entry)
        }
        .configurationDisplayName("레마 말씀 카드")
        .description("이번 주 주일 설교 말씀과 매일의 고백을 홈 화면에서 만나요.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])

        if #available(iOS 17.0, *) {
            return config.contentMarginsDisabled()
        } else {
            return config
        }
    }
}

struct RemaWidgetEntryView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.colorScheme) private var colorScheme
    let entry: RemaWidgetEntry

    var body: some View {
        let palette = RemaPalette.forScheme(colorScheme)
        Group {
            switch family {
            case .systemSmall:
                smallView(palette: palette)
            case .systemMedium:
                mediumView(palette: palette)
            default:
                largeView(palette: palette)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .remaWidgetBackground(palette.widgetCard)
    }

    // MARK: - Small (안드로이드 widget_rema_small.xml 대응)

    private func smallView(palette: RemaPalette) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(entry.today?.dayLabel ?? "레마")
                .font(.system(size: 11, weight: .bold))
                .foregroundStyle(palette.accent)
                .lineLimit(1)

            Text(entry.today?.bubble ?? "앱을 열어 우리 교회를 연결해 주세요")
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(palette.ink)
                .minimumScaleFactor(0.82)
                .lineLimit(5)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)

            HStack(spacing: 4) {
                Text(entry.today?.shortReference ?? "아직 받은 말씀이 없어요")
                    .font(.system(size: 11))
                    .foregroundStyle(palette.inkSoft)
                    .lineLimit(1)

                Spacer(minLength: 2)

                if let today = entry.today {
                    if entry.amenCount > 0 {
                        Text("\(entry.amenCount)")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(palette.inkSoft)
                            .lineLimit(1)
                    }
                    amenControl(today: today, palette: palette, label: nil, allowLinkOnIOS16: false)
                }
            }
        }
        .padding(14)
    }

    // MARK: - Medium (안드로이드 widget_rema_wide.xml 대응)

    private func mediumView(palette: RemaPalette) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(entry.today?.bubble ?? "앱을 열어 우리 교회를 연결해 주세요")
                .font(.system(size: 13))
                .foregroundStyle(palette.ink)
                .multilineTextAlignment(.center)
                .lineLimit(2)
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(palette.bubble, in: RoundedRectangle(cornerRadius: 14, style: .continuous))

            Spacer(minLength: 6)

            HStack(alignment: .bottom, spacing: 6) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(entry.today?.keySentence ?? "이번 주 말씀")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(palette.ink)
                        .lineLimit(2)

                    Text(entry.today?.subtitle ?? "아직 받은 말씀이 없어요")
                        .font(.system(size: 12))
                        .foregroundStyle(palette.inkSoft)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                if let today = entry.today {
                    amenControl(
                        today: today, palette: palette,
                        label: "아멘", allowLinkOnIOS16: true
                    )
                }
            }
        }
        .padding(14)
    }

    // MARK: - Large (안드로이드 widget_rema.xml 대응)

    private func largeView(palette: RemaPalette) -> some View {
        VStack(spacing: 0) {
            VStack(spacing: 0) {
                Text(entry.today?.bubble ?? "앱을 열어 우리 교회를 연결해 주세요")
                    .font(.system(size: 13))
                    .foregroundStyle(palette.ink)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 7)
                    .background(palette.bubble, in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                BubbleTailShape()
                    .fill(palette.bubble)
                    .frame(width: 14, height: 7)
            }

            RemaIllustrationView()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .padding(.vertical, 6)

            VStack(spacing: 2) {
                Text(entry.today?.keySentence ?? "이번 주 말씀")
                    .font(.system(size: 18, weight: .bold))
                    .foregroundStyle(palette.ink)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)

                Text(entry.today?.subtitle ?? "아직 받은 말씀이 없어요")
                    .font(.system(size: 12))
                    .foregroundStyle(palette.inkSoft)
                    .lineLimit(1)

                if let today = entry.today {
                    amenControl(
                        today: today, palette: palette,
                        label: entry.amenCount > 0 ? "아멘 · 오늘 \(entry.amenCount)명" : "아멘", allowLinkOnIOS16: true
                    )
                    .padding(.top, 6)
                }
            }
        }
        .padding(18)
    }

    // MARK: - 기도손 아멘 버튼 (iOS 17+ AppIntent / iOS 16 Deep Link). label이 없으면(작은 위젯) 기도손만

    @ViewBuilder
    private func amenControl(
        today: TodayWord,
        palette: RemaPalette,
        label: String?,
        allowLinkOnIOS16: Bool
    ) -> some View {
        let icon = HStack(spacing: 5) {
            PrayingHandsView(filled: today.amen, palette: palette)
                .frame(width: 20, height: 20)
            if let label {
                Text(label)
                    .font(.system(size: 13, weight: .bold))
                    .foregroundStyle(palette.ink)
                    .lineLimit(1)
                    .fixedSize()
            }
        }
        .padding(.horizontal, label == nil ? 6 : 12)
        .frame(height: label == nil ? 32 : 36)
        .background {
            if label != nil {
                Capsule()
                    .fill(today.amen ? palette.illusBg : palette.bubble)
                    .overlay(Capsule().strokeBorder(today.amen ? palette.accent : palette.amenLine))
            }
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel((today.amen ? "오늘 아멘 취소" : "오늘 아멘")
            + (entry.amenCount > 0 ? ", \(WordStore.amenSentence(count: entry.amenCount))" : ""))

        if #available(iOS 17.0, *) {
            Button(intent: ToggleAmenIntent()) {
                icon
            }
            .buttonStyle(.plain)
        } else if allowLinkOnIOS16, let url = URL(string: "rema://amen") {
            Link(destination: url) {
                icon
            }
        } else {
            icon
        }
    }
}

private extension View {
    @ViewBuilder
    func remaWidgetBackground(_ color: Color) -> some View {
        if #available(iOS 17.0, *) {
            containerBackground(for: .widget) {
                color
            }
        } else {
            background(color)
        }
    }
}
