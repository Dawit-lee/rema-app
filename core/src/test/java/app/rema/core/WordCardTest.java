package app.rema.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.openai.models.ReasoningEffort;
import java.util.List;
import org.junit.jupiter.api.Test;

class WordCardTest {

    private static WordCard card(String keySentence, List<String> days) {
        return new WordCard("포도나무와 가지", List.of("요한복음 15:1-8"), "", "나는 포도나무요 너희는 가지라", keySentence,
                List.of("가", "나", "다"), "하루 5분 말씀 앞에 머물기",
                days.stream().map(d -> new WordCard.DailyMeditation(d, "믿습니다.", "실천")).toList(),
                List.of());
    }

    @Test
    void validCardHasNoIssues() {
        assertEquals(List.of(), card("열매는 애씀이 아니라 머묾의 결과입니다", WordCard.WEEKDAYS).check());
    }

    @Test
    void flagsQuestionStyleMeditation() {
        WordCard questions = new WordCard("t", List.of("요한복음 14:6"), "", "", "핵심", List.of("가", "나", "다"), "적용",
                WordCard.WEEKDAYS.stream().map(d -> new WordCard.DailyMeditation(d, "믿고 있습니까?", "실천")).toList(),
                List.of());
        assertEquals(6, questions.check().size());
    }

    @Test
    void readsOldQuestionField() throws Exception {
        var m = new com.fasterxml.jackson.databind.ObjectMapper()
                .readValue("{\"day\":\"월\",\"question\":\"옛 질문\",\"action\":\"실천\"}", WordCard.DailyMeditation.class);
        assertEquals("옛 질문", m.confession());
    }

    @Test
    void flagsLongKeySentenceAndMissingDay() {
        List<String> issues = card("가".repeat(41), List.of("월", "화", "수", "목", "금")).check();
        assertEquals(2, issues.size());
        assertTrue(issues.get(0).contains("41자"));
        assertTrue(issues.get(1).contains("월화수목금"));
    }

    // API를 호출하지 않고, 카드 레코드가 구조화 출력 스키마로 변환되는지만 확인한다.
    @Test
    void cardSchemaBuildsIntoRequest() {
        var params = CardGenerator.params("메모", CardPrompt.SourceKind.MEMO, "gpt-5.5", ReasoningEffort.MEDIUM);
        String schema = params.rawParams()._text().toString();
        assertTrue(schema.contains("keySentence"), schema);
        assertTrue(schema.contains("dailyMeditations"), schema);
    }
}
