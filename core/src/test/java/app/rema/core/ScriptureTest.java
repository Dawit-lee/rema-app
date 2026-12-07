package app.rema.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScriptureTest {

    @Test
    void parsesCommonReferenceStyles() {
        assertEquals("요한복음 14:6", BibleReference.parse("요한복음 14:6").orElseThrow().label());
        assertEquals("마태복음 1:22-23", BibleReference.parse("마태복음 1:22-23").orElseThrow().label());
        assertEquals("로마서 8:28", BibleReference.parse("로마서 8장 28절").orElseThrow().label());
        assertEquals("요한일서 5:11-12", BibleReference.parse("요한1서 5:11-12").orElseThrow().label());
        assertEquals("요한일서 5:11", BibleReference.parse("요일 5:11").orElseThrow().label());
        assertEquals("시편 23편", BibleReference.parse("시편 23편").orElseThrow().label());
        assertEquals(43, BibleReference.parse("요 14:6").orElseThrow().book());
        assertTrue(BibleReference.parse("어딘가 3:16").isEmpty());
    }

    @Test
    void parsesVersesFromChapterPage() {
        String html = "<ol start=001><li><font class=tk4l>첫째 절</font><li><font class=tk4l><a href=\"x\">예수</a>께서 이르시되</font></ol>";
        assertEquals(List.of("첫째 절", "예수께서 이르시되"), BibleText.parse(html));
    }

    @Test
    void keepsAiVerseOnlyWhenItIsInTheOfficialText() {
        String official = "예수께서 이르시되 내가 곧 길이요 진리요 생명이니 나로 말미암지 않고는 아버지께로 올 자가 없느니라";
        assertEquals("내가 곧 길이요 진리요 생명이니", ScriptureVerifier.keyVerseFrom("내가 곧 길이요 진리요 생명이니", official));
        // 받아쓰기 오류("그 길이요")는 공식 본문의 같은 자리로 바로잡힌다
        assertEquals("내가 곧 길이요 진리요 생명이니", ScriptureVerifier.keyVerseFrom("내가 그 길이요 진리요 생명이니", official));
        // 전혀 다른 문장이면 공식 본문 앞부분(50자 이내)
        String fallback = ScriptureVerifier.keyVerseFrom("전혀 다른 문장입니다", official);
        assertTrue(official.startsWith(fallback.replace("…", "")), fallback);
        assertTrue(fallback.length() <= WordCard.KEY_VERSE_MAX, fallback);
    }

    @Test
    void splitsStoredQuoteIntoVersesOnlyWhenItMatchesTheOfficialText(@TempDir Path cache) throws Exception {
        // 받아 둔 장(캐시)만 쓰므로 네트워크 없이 돈다
        Files.createDirectories(cache.resolve("RHV"));
        Files.write(cache.resolve("RHV/2-16.txt"), List.of("첫 절", "둘째 절", "셋째 절", "넷째 절"));
        BibleText bible = new BibleText(BibleText.Version.RHV, cache);

        assertEquals(List.of(new BibleText.Verse(2, "둘째 절"), new BibleText.Verse(3, "셋째 절")),
                bible.quoteVerses("출애굽기 16:2-3", "둘째 절 셋째 절"));
        assertEquals("둘째 절 셋째 절", bible.text(BibleReference.parse("출애굽기 16:2-3").orElseThrow()));
        // 한 절, 본문이 다름(예전 번역본으로 만든 카드), 해석 못 하는 표기는 나누지 않는다
        assertTrue(bible.quoteVerses("출애굽기 16:2", "둘째 절").isEmpty());
        assertTrue(bible.quoteVerses("출애굽기 16:2-3", "둘째 절 다른 절").isEmpty());
        assertTrue(bible.quoteVerses("어딘가 3:16", "둘째 절 셋째 절").isEmpty());
        assertTrue(bible.quoteVerses("출애굽기 16:3-9", "셋째 절 넷째 절").isEmpty());
    }

    @Test
    void chapterOnlyReferenceDoesNotFillVerseOne(@TempDir Path cache) throws Exception {
        // 다른교회 11/29: '신명기 21장'만 적혀 keyVerse가 21:1(피살한 시체)로 바뀌던 것
        Files.createDirectories(cache.resolve("RHV"));
        Files.write(cache.resolve("RHV/5-21.txt"), List.of("피살한 시체가 들에 엎드러진 것을", "둘째 절", "네가 나가서 적군과 싸울 때에"));
        ScriptureVerifier verifier = new ScriptureVerifier(new BibleText(BibleText.Version.RHV, cache));

        WordCard picked = verifier.verify(card("네가 나가서 적군과 사울 때")); // 받아쓰기 오타
        assertEquals("네가 나가서 적군과 싸울 때", picked.keyVerse(), "그 장에 있는 말씀이면 공식 표기로");
        assertEquals(List.of("신명기 21장"), picked.scriptureReferences());
        assertEquals("", picked.scriptureQuote(), "장 전체를 인용하지 않는다");

        WordCard other = verifier.verify(card("전혀 다른 문장입니다"));
        assertEquals("전혀 다른 문장입니다", other.keyVerse(), "1절로 채우지 않는다");
        assertTrue(other.uncertainPoints().stream().anyMatch(n -> n.contains("장까지만")), other.uncertainPoints().toString());
    }

    @Test
    void videoTitleGoesIntoThePromptOnlyWhenGiven() {
        String title = "[주일연합예배] 2026년 11월 29일 (주일) 예수의 신부가 되는 자격 신 21:10-14";
        assertTrue(CardPrompt.userMessage("원문", CardPrompt.SourceKind.TRANSCRIPT, title)
                .contains("<video-title>" + title + "</video-title>"));
        assertTrue(!CardPrompt.userMessage("메모", CardPrompt.SourceKind.MEMO).contains("video-title"));
        assertTrue(CardPrompt.SYSTEM.contains("<video-title>"));
    }

    private static WordCard card(String keyVerse) {
        return new WordCard("제목", List.of("신명기 21장"), "", keyVerse, "", List.of(), "", List.of(), List.of());
    }
}
