package app.rema.core;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import java.util.ArrayList;
import java.util.List;

/**
 * 이번 주 말씀 카드. Claude 구조화 출력의 스키마로도 쓰인다.
 * 나중에 앱 서버(Spring Boot)로 그대로 옮길 수 있도록 SDK 호출 없이 정의만 둔다.
 */
public record WordCard(
        @JsonPropertyDescription("설교 제목. 원문에 없으면 핵심 메시지를 담아 짧게 지은 제목")
        String sermonTitle,

        @JsonPropertyDescription("본문 성경구절 표기. 예: \"요한복음 15:1-5\". 원문에 언급된 것만")
        List<String> scriptureReferences,

        @JsonPropertyDescription("원문에 실제로 인용된 본문 구절 문장. 원문에 인용이 없으면 빈 문자열 (기억으로 채우지 말 것)")
        String scriptureQuote,

        @JsonPropertyDescription("첫 번째 본문 구절의 말씀을 짧게. 설교자가 읽은 부분에서만, 공백 포함 50자 이내. 읽지 않았으면 빈 문자열")
        String keyVerse,

        @JsonPropertyDescription("이번 주 붙들 핵심 한 문장. 공백 포함 40자 이내")
        String keySentence,

        @JsonPropertyDescription("설교 요약 3줄. 한 줄에 한 문장")
        List<String> summary,

        @JsonPropertyDescription("설교자가 제시한 이번 주 삶의 적용점 한두 문장")
        String application,

        @JsonPropertyDescription("월요일부터 토요일까지 하루 하나씩, 정확히 6개")
        List<DailyMeditation> dailyMeditations,

        @JsonPropertyDescription("받아쓰기 오류 의심, 구절 불명확 등 사용자가 검토 때 확인해야 할 부분. 없으면 빈 배열")
        List<String> uncertainPoints) {

    public static final List<String> WEEKDAYS = List.of("월", "화", "수", "목", "금", "토");

    /** 위젯 한 줄에 무리 없이 들어가는 길이(공백 포함) */
    public static final int KEY_SENTENCE_MAX = 40;

    /** 위젯 두 줄에 들어가는 본문 말씀 길이(공백 포함) */
    public static final int KEY_VERSE_MAX = 50;

    public record DailyMeditation(
            @JsonPropertyDescription("요일 한 글자: 월, 화, 수, 목, 금, 토 중 하나")
            String day,

            @JsonPropertyDescription("그날 하루 마음에 품을 고백 한 문장. 질문이 아닌 확정형(예: \"나는 ~을 믿습니다.\")")
            @JsonAlias("question") // 질문형이던 예전 카드 파일도 읽는다
            String confession,

            @JsonPropertyDescription("그날 실천할 수 있는 작고 구체적인 행동 한 문장")
            String action) {}

    /** 스키마로 강제하기 어려운 규칙(개수, 길이)을 생성 후 점검해서 검토자에게 보여준다. */
    public List<String> check() {
        List<String> issues = new ArrayList<>();
        if (keySentence.length() > KEY_SENTENCE_MAX) {
            issues.add("핵심 문장이 %d자로 %d자를 넘음".formatted(keySentence.length(), KEY_SENTENCE_MAX));
        }
        if (keyVerse.length() > KEY_VERSE_MAX) {
            issues.add("본문 말씀이 %d자로 %d자를 넘음".formatted(keyVerse.length(), KEY_VERSE_MAX));
        }
        if (summary.size() != 3) {
            issues.add("요약이 %d줄 (3줄이어야 함)".formatted(summary.size()));
        }
        List<String> days = dailyMeditations.stream().map(DailyMeditation::day).toList();
        if (!days.equals(WEEKDAYS)) {
            issues.add("요일별 묵상 순서/개수가 다름: " + String.join("", days));
        }
        dailyMeditations.stream()
                .filter(m -> m.confession().strip().endsWith("?"))
                .forEach(m -> issues.add(m.day() + "요일 묵상이 질문형임 (확정형이어야 함)"));
                if (scriptureReferences.isEmpty()) {
            issues.add("본문 성경구절을 찾지 못함");
        }
        return issues;
    }
}
