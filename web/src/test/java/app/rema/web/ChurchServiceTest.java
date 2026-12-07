package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

class ChurchServiceTest {

    static final String EXAMPLE = "UC000000000000000example";
    static final String OTHER = "UC00000000000000000other";

    /** 유튜브 대신: 주소에 "other"가 있으면 OTHER 채널, 아니면 EXAMPLE. latest가 있으면 맨 위에 새 영상(true면 생중계 중) */
    static class FakeFeed extends YoutubeFeed {
        Boolean latest;

        @Override
        public String resolveChannelId(String url) {
            int i = url.indexOf("@new"); // @new1, @new2 …: 저마다 다른 새 교회
            return url.contains("other") ? OTHER : i >= 0 ? "UC" + url.substring(i + 1) : EXAMPLE;
        }

        @Override
        public Long subscribers(String channelId) {
            return 1200L;
        }

        @Override
        public Channel fetch(String channelId) {
            List<Video> videos = new java.util.ArrayList<>();
            if (latest != null) {
                videos.add(new Video("aaaaaaaaaa4", "[다른교회] 생중계 설교 - 김 목사", "2026-11-16", latest));
            }
            videos.addAll(List.of(
                    new Video("aaaaaaaaaa3", "[다른교회] 새 설교 - 김 목사", "2026-11-09"),
                    new Video("aaaaaaaaaa2", "성가대 찬양", "2026-11-09"),
                    new Video("aaaaaaaaaa1", "[다른교회] 지난 설교 - 김 목사", "2026-11-02")));
            return new Channel(channelId, channelId.equals(OTHER) ? "다른교회" : "예시교회", videos);
        }
    }

    @TempDir
    Path data;
    SermonService sermons = mock(SermonService.class);

    ChurchService service(int limit) throws IOException {
        SermonStore store = new SermonStore(data.toString());
        return new ChurchService(new FakeFeed(), sermons, store, data.toString(), limit, 5, 100);
    }

    @Test
    void movesOldChannelJsonToPrimaryChurchAndKeepsIt() throws Exception {
        String old = """
                {"url":"https://www.youtube.com/@example-church","channelId":"%s","channelName":"예시교회","keyword":"목사",
                 "lastCheckedAt":"2026-11-09T10:00:00+09:00","lastError":null,"seenVideoIds":["v1","v2"],
                 "sermonTitles":["왜한길인가"],"recent":[{"videoId":"v1","title":"t","publishedAt":"2026-11-09","result":"설교 아님"}]}
                """.formatted(EXAMPLE);
        Files.writeString(data.resolve("channel.json"), old);

        SermonStore store = new SermonStore(data.toString());
        ChurchService churches = new ChurchService(new FakeFeed(), sermons, store, data.toString(), 5, 5, 100);

        Church church = churches.find(ChurchService.DEFAULT_ID).orElseThrow();
        assertEquals(EXAMPLE, church.id);
        assertEquals(Church.Status.APPROVED, church.status);
        assertTrue(church.primary);
        assertEquals(2, church.seenVideoIds.size());
        assertEquals(1, church.recent.size());
        assertEquals(EXAMPLE, store.primaryId());
        assertEquals(old, Files.readString(data.resolve("channel.json")), "원본은 그대로");

        // 다시 켜도 두 번 옮기지 않고 저장된 교회를 읽는다
        ChurchService again = new ChurchService(new FakeFeed(), sermons, store, data.toString(), 5, 5, 100);
        assertEquals(1, again.all().size());
    }

    @Test
    void sameChannelIsOneRequestCountedOncePerPerson() throws Exception {
        ChurchService churches = service(5);
        churches.request("https://www.youtube.com/@other", "", "1.1.1.1");
        churches.request("https://youtu.be/other123456", "담당자 010-0000-0000", "1.1.1.1");
        Church church = churches.request("https://m.youtube.com/watch?v=other", null, "2.2.2.2");

        assertEquals(1, churches.all().size());
        assertEquals(2, church.requestCount);
        assertEquals("다른교회", church.name);
        assertEquals(1200L, church.subscribers);
        assertEquals(3, church.recentTitles.size());
        assertEquals("담당자 010-0000-0000", church.contact);
        assertEquals(Church.Status.REQUESTED, church.status);
    }

    @Test
    void rejectsNonYoutubeAndTooManyRequests() throws Exception {
        ChurchService churches = service(5);
        assertThrows(ResponseStatusException.class, () -> churches.request("https://example.com/other", null, "ip"));
        // 셀모임이 같은 와이파이로 이미 있는 교회를 신청: 5번 제한에 걸리지 않는다
        churches.request("https://www.youtube.com/@other", null, "ip");
        for (int i = 0; i < 20; i++) {
            churches.request("https://www.youtube.com/@other", null, "ip");
        }
        // 새 교회 신청은 IP당 하루 5곳 (@other 포함)
        for (int i = 1; i <= 4; i++) {
            churches.request("https://www.youtube.com/@new" + i, null, "ip");
        }
        ResponseStatusException tooMany = assertThrows(ResponseStatusException.class,
                () -> churches.request("https://www.youtube.com/@new5", null, "ip"));
        assertEquals(429, tooMany.getStatusCode().value());
        churches.request("https://www.youtube.com/@new5", null, "other-ip");
        // 모든 시도는 하루 100번까지
        for (int i = 26; i < ChurchService.ATTEMPTS_PER_DAY; i++) {
            churches.request("https://www.youtube.com/@other", null, "ip");
        }
        assertEquals(429, assertThrows(ResponseStatusException.class,
                () -> churches.request("https://www.youtube.com/@other", null, "ip")).getStatusCode().value());
    }

    @Test
    void approveStartsOnlyLatestSermonAndClearsContact() throws Exception {
        ChurchService churches = service(5);
        churches.request("https://www.youtube.com/@other", "연락처", "ip");
        Church church = churches.decide(OTHER, "approve", "목사", "공식 채널 확인");

        assertEquals(Church.Status.APPROVED, church.status);
        assertNull(church.contact);
        assertEquals(3, church.seenVideoIds.size());
        verify(sermons, times(1)).submit(any(), any(), eq("유튜브 · [다른교회] 새 설교 - 김 목사"), eq(OTHER));
        assertEquals("말씀 카드 만드는 중", church.recent.get(0).result());
        assertEquals("지난 설교 (건너뜀)", church.recent.get(2).result());
    }

    @Test
    void keywordChangeRechecksRecentVideosButStartsOnlyLatest() throws Exception {
        ChurchService churches = service(5);
        churches.request("https://youtube.com/@other", null, "ip");
        churches.decide(OTHER, "approve", "없는단어", null);
        churches.check(OTHER);
        assertEquals("설교 아님", churches.find(OTHER).orElseThrow().recent.get(0).result());

        churches.decide(OTHER, "keyword", "목사 -지난", null);
        churches.check(OTHER);
        Church church = churches.find(OTHER).orElseThrow();
        assertEquals(Church.Status.APPROVED, church.status);
        assertEquals("말씀 카드 만드는 중", church.recent.get(0).result());
        assertEquals("설교 아님", church.recent.get(2).result());
    }

    @Test
    void previewCountsWithoutSavingOrStartingCards() throws Exception {
        ChurchService churches = service(5);
        churches.request("https://youtube.com/@other", null, "ip");

        ChurchService.Preview none = churches.preview(OTHER, "없는단어");
        assertEquals(0, none.count());
        assertNull(none.latest());
        ChurchService.Preview found = churches.preview(OTHER, " 목사 -지난 ");
        assertEquals("목사 -지난", found.keyword());
        assertEquals(1, found.count());
        assertEquals(3, found.total());
        assertEquals("[다른교회] 새 설교 - 김 목사", found.latest());
        assertEquals(2, churches.preview(OTHER, null).count(), "빈 칸이면 저장된 단어(목사)");

        Church church = churches.find(OTHER).orElseThrow();
        assertEquals(ChurchService.DEFAULT_KEYWORD, church.keyword);
        assertTrue(church.seenVideoIds.isEmpty());
        assertEquals(Church.Status.REQUESTED, church.status);
        verify(sermons, never()).submit(any(), any(), any(), any());
    }

    @Test
    void liveVideoWaitsUntilBroadcastEnds() throws Exception {
        FakeFeed feed = new FakeFeed();
        ChurchService churches = new ChurchService(feed, sermons, new SermonStore(data.toString()), data.toString(), 5, 5, 100);
        churches.request("https://youtube.com/@other", null, "ip");
        churches.decide(OTHER, "approve", null, null); // 지난 영상 3편은 승인 때 확인함

        String title = "유튜브 · [다른교회] 생중계 설교 - 김 목사";
        feed.latest = true;
        churches.check(OTHER);
        assertTrue(!churches.find(OTHER).orElseThrow().seenVideoIds.contains("aaaaaaaaaa4"), "생중계 중에는 확인한 것으로 두지 않는다");
        verify(sermons, never()).submit(any(), any(), eq(title), any());

        feed.latest = false; // 방송이 끝나 일반 영상이 됨
        churches.check(OTHER);
        verify(sermons, times(1)).submit(any(), any(), eq(title), eq(OTHER));
    }

    @Test
    void approvalStopsAtLimit()throws Exception {
        ChurchService churches = service(1);
        churches.request("https://www.youtube.com/@example", null, "ip");
        churches.request("https://www.youtube.com/@other", null, "ip");
        churches.decide(EXAMPLE, "approve", null, null);
        assertThrows(IllegalStateException.class, () -> churches.decide(OTHER, "approve", null, null));
        assertEquals(Church.Status.REQUESTED, churches.find(OTHER).orElseThrow().status);

        churches.decide(EXAMPLE, "stop", null, null);
        churches.decide(OTHER, "approve", null, null);
        assertEquals(1, churches.activeCount());
    }

    @Test
    void sermonsWithoutChurchBelongToPrimary() throws Exception {
        SermonStore store = new SermonStore(data.toString());
        store.setPrimaryId(EXAMPLE);
        store.save(new Sermon("a", "2026-11-01T00:00:00+09:00", "옛 설교", Sermon.Status.DONE, null, null, null, null, null));
        store.save(new Sermon("b", "2026-11-02T00:00:00+09:00", "다른 교회", Sermon.Status.DONE, null, null, null, null, OTHER));

        assertEquals("a", store.current(null).orElseThrow().id());
        assertEquals("a", store.current(EXAMPLE).orElseThrow().id());
        assertEquals("b", store.current(OTHER).orElseThrow().id());
        assertEquals(1, store.of(null).size());
    }
}
