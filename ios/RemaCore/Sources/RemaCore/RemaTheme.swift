import SwiftUI

/// 안드로이드 `colors.xml`(낮/밤) 및 `rema.css`와 동일한 위젯 A안 색표.
public struct RemaPalette: Sendable {
    public let accent: Color
    public let paper: Color
    public let ink: Color
    public let inkSoft: Color
    public let widgetCard: Color
    public let widgetWall: Color
    public let bubble: Color
    public let amenLine: Color
    public let illusBg: Color
    public let illusLight: Color
    public let illusPage: Color
    public let illusPageLine: Color
    public let illusTextLine: Color

    public static func forScheme(_ scheme: ColorScheme) -> RemaPalette {
        scheme == .dark ? dark : light
    }

    public static let light = RemaPalette(
        accent: Color(hex: 0x8A3F2F),
        paper: Color(hex: 0xF7F2EA),
        ink: Color(hex: 0x26221E),
        inkSoft: Color(hex: 0x625950),
        widgetCard: Color(hex: 0xF7F2EA),
        widgetWall: Color(hex: 0x6E6258),
        bubble: Color(hex: 0xFFFFFF),
        amenLine: Color(hex: 0xE3D8CC),
        illusBg: Color(hex: 0xEFE3D6),
        illusLight: Color(hex: 0xFFF4D6),
        illusPage: Color(hex: 0xFFFFFF),
        illusPageLine: Color(hex: 0xC9B8A6),
        illusTextLine: Color(hex: 0xE3D8CC)
    )

    public static let dark = RemaPalette(
        accent: Color(hex: 0xE3A58E),
        paper: Color(hex: 0x1B1815),
        ink: Color(hex: 0xF1ECE5),
        inkSoft: Color(hex: 0xB5ABA0),
        widgetCard: Color(hex: 0x221E1A),
        widgetWall: Color(hex: 0x3E3630),
        bubble: Color(hex: 0x312A24),
        amenLine: Color(hex: 0x4A4038),
        illusBg: Color(hex: 0x3A2F27),
        illusLight: Color(hex: 0x5C5236),
        illusPage: Color(hex: 0xE9E4DD),
        illusPageLine: Color(hex: 0x8C7F72),
        illusTextLine: Color(hex: 0xC9BFB4)
    )
}

public extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}

/// 안드로이드 `illustration.xml`과 동일한 펼친 성경·새싹 일러스트(160×120 기준).
public struct RemaIllustrationView: View {
    @Environment(\.colorScheme) private var colorScheme
    private let overrideScheme: ColorScheme?

    public init(colorScheme: ColorScheme? = nil) {
        self.overrideScheme = colorScheme
    }

    public var body: some View {
        let palette = RemaPalette.forScheme(overrideScheme ?? colorScheme)
        Canvas { context, size in
            let scale = min(size.width / 160.0, size.height / 120.0)
            let dx = (size.width - 160.0 * scale) / 2.0
            let dy = (size.height - 120.0 * scale) / 2.0

            func pt(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
                CGPoint(x: dx + x * scale, y: dy + y * scale)
            }

            // 부드러운 원 배경 (80, 60, r=54)
            let bgRect = CGRect(x: dx + 26 * scale, y: dy + 6 * scale, width: 108 * scale, height: 108 * scale)
            context.fill(Path(ellipseIn: bgRect), with: .color(palette.illusBg))

            // 빛 (80, 38, r=20)
            let lightRect = CGRect(x: dx + 60 * scale, y: dy + 18 * scale, width: 40 * scale, height: 40 * scale)
            context.fill(Path(ellipseIn: lightRect), with: .color(palette.illusLight))

            // 왼쪽 페이지
            var leftPage = Path()
            leftPage.move(to: pt(80, 70))
            leftPage.addCurve(to: pt(38, 66), control1: pt(68, 63), control2: pt(52, 62))
            leftPage.addLine(to: pt(38, 96))
            leftPage.addCurve(to: pt(80, 100), control1: pt(52, 92), control2: pt(68, 93))
            leftPage.closeSubpath()
            context.fill(leftPage, with: .color(palette.illusPage))
            context.stroke(leftPage, with: .color(palette.illusPageLine), lineWidth: 1.5 * scale)

            // 오른쪽 페이지
            var rightPage = Path()
            rightPage.move(to: pt(80, 70))
            rightPage.addCurve(to: pt(122, 66), control1: pt(92, 63), control2: pt(108, 62))
            rightPage.addLine(to: pt(122, 96))
            rightPage.addCurve(to: pt(80, 100), control1: pt(108, 92), control2: pt(92, 93))
            rightPage.closeSubpath()
            context.fill(rightPage, with: .color(palette.illusPage))
            context.stroke(rightPage, with: .color(palette.illusPageLine), lineWidth: 1.5 * scale)

            // 글줄
            var lines = Path()
            lines.move(to: pt(46, 74)); lines.addLine(to: pt(70, 72))
            lines.move(to: pt(46, 81)); lines.addLine(to: pt(70, 79))
            lines.move(to: pt(46, 88)); lines.addLine(to: pt(64, 86))
            lines.move(to: pt(90, 72)); lines.addLine(to: pt(114, 74))
            lines.move(to: pt(90, 79)); lines.addLine(to: pt(114, 81))
            lines.move(to: pt(96, 86)); lines.addLine(to: pt(114, 88))
            context.stroke(
                lines,
                with: .color(palette.illusTextLine),
                style: StrokeStyle(lineWidth: 1.5 * scale, lineCap: .round)
            )

            // 새싹 줄기
            var stem = Path()
            stem.move(to: pt(80, 70))
            stem.addLine(to: pt(80, 46))
            context.stroke(
                stem,
                with: .color(Color(hex: 0x6FA56E)),
                style: StrokeStyle(lineWidth: 2.5 * scale, lineCap: .round)
            )

            // 왼쪽 잎
            var leftLeaf = Path()
            leftLeaf.move(to: pt(80, 56))
            leftLeaf.addCurve(to: pt(66, 40), control1: pt(70, 55), control2: pt(64, 48))
            leftLeaf.addCurve(to: pt(80, 56), control1: pt(74, 41), control2: pt(80, 48))
            leftLeaf.closeSubpath()
            context.fill(leftLeaf, with: .color(Color(hex: 0x8DBF8B)))

            // 오른쪽 잎
            var rightLeaf = Path()
            rightLeaf.move(to: pt(80, 50))
            rightLeaf.addCurve(to: pt(98, 38), control1: pt(88, 46), control2: pt(96, 46))
            rightLeaf.addCurve(to: pt(80, 50), control1: pt(90, 35), control2: pt(82, 40))
            rightLeaf.closeSubpath()
            context.fill(rightLeaf, with: .color(Color(hex: 0xA7D3A1)))
        }
        .aspectRatio(160.0 / 120.0, contentMode: .fit)
    }
}

/// 기도손(24×24 기준). 안드로이드 `ic_pray_*.xml`, 웹 `fragments.html`의 pray와 같은 그림. 아멘하면 채운다.
public struct PrayingHandsView: View {
    private let filled: Bool
    private let palette: RemaPalette

    public init(filled: Bool, palette: RemaPalette) {
        self.filled = filled
        self.palette = palette
    }

    public var body: some View {
        Canvas { context, size in
            let scale = min(size.width, size.height) / 24.0
            context.scaleBy(x: scale, y: scale)
            var hands = Path()
            var lines = Path()
            lines.move(to: CGPoint(x: 12, y: 3))
            lines.addLine(to: CGPoint(x: 12, y: 15.6))
            for mirrored in [false, true] {
                func pt(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: mirrored ? 24 - x : x, y: y) }
                hands.move(to: pt(12, 2.6))
                hands.addCurve(to: pt(10, 4.4), control1: pt(10.9, 2.6), control2: pt(10.2, 3.4))
                hands.addLine(to: pt(9, 9.4))
                hands.addLine(to: pt(7.3, 11.1))
                hands.addQuadCurve(to: pt(6.8, 13.8), control: pt(6.2, 12.3))
                hands.addLine(to: pt(4, 18.6))
                hands.addLine(to: pt(6.9, 21.4))
                hands.addLine(to: pt(12, 15.8))
                hands.closeSubpath()
                lines.move(to: pt(9, 9.4))
                lines.addCurve(to: pt(10.9, 12.8), control1: pt(9.3, 10.7), control2: pt(9.9, 11.8))
            }
            if filled { context.fill(hands, with: .color(palette.accent)) }
            context.stroke(hands, with: .color(palette.accent), style: StrokeStyle(lineWidth: 1.6, lineCap: .round, lineJoin: .round))
            context.stroke(
                lines,
                with: .color(filled ? palette.widgetCard : palette.accent),
                style: StrokeStyle(lineWidth: filled ? 1.1 : 1.6, lineCap: .round)
            )
        }
    }
}

/// 말풍선 아래 작은 꼬리 삼각형.
public struct BubbleTailShape: Shape {
    public init() {}

    public func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.minX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.midX, y: rect.maxY))
        path.closeSubpath()
        return path
    }
}

/// 카드 공유 이미지 렌더링용 정적 큰 카드 뷰(안드로이드 `CardShare`와 동일 구도).
public struct RemaShareCardView: View {
    public let today: TodayWord

    public init(today: TodayWord) {
        self.today = today
    }

    public var body: some View {
        let palette = RemaPalette.light
        VStack(spacing: 12) {
            VStack(spacing: 0) {
                VStack(spacing: 0) {
                    Text(today.bubble)
                        .font(.system(size: 14, weight: .regular))
                        .foregroundStyle(palette.ink)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(palette.bubble, in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                    BubbleTailShape()
                        .fill(palette.bubble)
                        .frame(width: 14, height: 7)
                }

                RemaIllustrationView(colorScheme: .light)
                    .frame(height: 112)
                    .padding(.vertical, 8)

                VStack(spacing: 3) {
                    Text(today.keySentence)
                        .font(.system(size: 19, weight: .bold))
                        .foregroundStyle(palette.ink)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)

                    Text(today.subtitle)
                        .font(.system(size: 12, weight: .regular))
                        .foregroundStyle(palette.inkSoft)
                        .lineLimit(1)
                }
            }
            .padding(20)
            .frame(maxWidth: .infinity)
            .background(palette.widgetCard, in: RoundedRectangle(cornerRadius: 24, style: .continuous))

            Text("레마 · 이번 주 말씀")
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(.white)
        }
        .padding(.horizontal, 24)
        .padding(.top, 24)
        .padding(.bottom, 18)
        .frame(width: 360)
        .background(palette.widgetWall)
    }
}
