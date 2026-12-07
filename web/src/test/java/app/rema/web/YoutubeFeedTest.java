package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class YoutubeFeedTest {

    @Test
    void keepsOnlyVideoRows() {
        String output = "WARNING: something\n"
                + "예시교회\tAAAAAAAAAA1\tNA\t[예시교회] 출애굽기 21. 일용할 양식 - 홍길동 목사\n"
                + "\n"
                + "예시교회\tBBBBBBBBBB2\tis_live\t[예시교회] 생수의 강 - 홍길동 목사\n";
        var rows = YoutubeFeed.parse(output);
        assertEquals(2, rows.size());
        assertArrayEquals(new String[] {"예시교회", "BBBBBBBBBB2", "is_live", "[예시교회] 생수의 강 - 홍길동 목사"}, rows.get(1));
    }

    @Test
    void readsChannelUrlFromOembed() throws Exception {
        assertEquals("https://www.youtube.com/@example-church", YoutubeFeed.authorUrl(
                "{\"title\":\"[예시교회] 선한 양심을 가지라!\",\"author_name\":\"예시교회\",\"author_url\":\"https://www.youtube.com/@example-church\"}"));
        org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                () -> YoutubeFeed.authorUrl("{\"author_url\":\"https://evil.example/@x\"}"));
        org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> YoutubeFeed.authorUrl("{}"));
    }

    @Test
    void readsSubscribers() {
        assertEquals(5950L, YoutubeFeed.parseSubscribers("예시교회\tAAAAAAAAAA1\t제목\nFOLLOWERS 5950\n"));
        assertEquals(null, YoutubeFeed.parseSubscribers("FOLLOWERS NA\n"));
    }

    @Test
    void normalizesSermonTitles() {
        assertEquals("왜한길인가", ChurchService.normalizeTitle("[예시교회] 왜, 한 길인가? - 홍길동 목사"));
        assertEquals("생수의강", ChurchService.normalizeTitle("생수의 강 - 홍길동 목사"));
        assertTrue(ChurchService.isSermon("목사", "왜, 한 길인가? - 홍길동 목사"));
        assertTrue(ChurchService.isSermon("주일2부예배 -찬양", "[주일2부예배] 2025년 11월 23일 (주일) 내 안에 거하라 요 15:1-5"));
        assertFalse(ChurchService.isSermon("주일2부예배 -찬양", "[주일2부예배] 2025년 11월 23일 (주일) 찬양"));
        assertFalse(ChurchService.isSermon("주일2부예배 -찬양", "[새벽기도] 2026년 9월 9일 (수) 마 13:24-30"));
        String both = "주일연합예배, 주일2부예배 -찬양";
        assertTrue(ChurchService.isSermon(both, "[주일연합예배] 2026년 11월 8일 (주일) 감사의 화목제물은 그 날에 먹으라 레 7:15"));
        assertTrue(ChurchService.isSermon(both, "[주일2부예배] 2025년 11월 23일 (주일) 내 안에 거하라 요 15:1-5"));
        assertFalse(ChurchService.isSermon(both, "[주일2부예배] 2025년 11월 23일 (주일) 찬양"));
        assertFalse(ChurchService.isSermon(both, "[수요말씀집회] 2026년 11월 11일 (수) 출 30:34-38"));
        assertFalse(ChurchService.isSermon(" , ", "아무 제목"));
    }
}
