package app.rema.validation;

import app.rema.core.WordCard;
import java.util.ArrayList;
import java.util.List;

/** 검토자가 읽기 쉽도록 카드를 Markdown으로 그린다. */
final class CardMarkdown {

    private CardMarkdown() {}

    static String render(WordCard card, List<String> issues) {
        List<String> lines = new ArrayList<>();
        lines.add("# " + card.sermonTitle());
        lines.add("");
        String refs = card.scriptureReferences().isEmpty() ? "(찾지 못함)" : String.join(", ", card.scriptureReferences());
        lines.add("**본문:** " + refs);
        if (!card.scriptureQuote().isBlank()) {
            lines.add("");
            lines.add("> " + card.scriptureQuote());
        }
        lines.add("");
        lines.add("## 위젯 미리보기");
        lines.add("");
        lines.add("```");
        lines.add(card.keySentence());
        lines.add("— " + (card.scriptureReferences().isEmpty() ? "" : card.scriptureReferences().getFirst()));
        if (card.keyVerse() != null && !card.keyVerse().isBlank()) {
            lines.add(card.keyVerse());
        }
        lines.add("```");
        lines.add("");
        lines.add("## 요약");
        lines.add("");
        card.summary().forEach(s -> lines.add("- " + s));
        lines.add("");
        lines.add("## 이번 주 적용");
        lines.add("");
        lines.add(card.application());
        lines.add("");
        lines.add("## 요일별 묵상");
        lines.add("");
        lines.add("| 요일 | 오늘의 고백 | 오늘의 실천 |");
        lines.add("| --- | --- | --- |");
        card.dailyMeditations().forEach(m ->
                lines.add("| %s | %s | %s |".formatted(m.day(), m.confession(), m.action())));
        lines.add("");
        lines.add("## 검토할 부분");
        lines.add("");
        if (card.uncertainPoints().isEmpty()) {
            lines.add("- (AI가 표시한 불확실한 부분 없음)");
        } else {
            card.uncertainPoints().forEach(p -> lines.add("- " + p));
        }
        issues.forEach(i -> lines.add("- ⚠️ 형식 점검: " + i));
        return String.join("\n", lines) + "\n";
    }
}
