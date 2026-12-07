package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.rema.core.BibleText;
import app.rema.core.CardGenerator;
import app.rema.core.CardPrompt.SourceKind;
import app.rema.core.Transcriber;
import app.rema.core.WordCard;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** AWS가 유튜브 음성을 못 받아 멈춘 설교에 집 Mac이 받은 음성을 붙여 같은 설교로 잇는다. OpenAI는 부르지 않는다. */
class YoutubeAudioResumeTest {

    @TempDir
    Path data;

    SermonStore store;
    Transcriber transcriber = mock(Transcriber.class);
    CardGenerator generator = mock(CardGenerator.class);
    SermonService service;
    Alerts alerts = mock(Alerts.class);
    GeminiTranscriber gemini = mock(GeminiTranscriber.class);

    static final WordCard CARD = new WordCard("제목", List.of(), "", "", "", List.of(), "", List.of(), List.of());
    static final MockMultipartFile AUDIO = new MockMultipartFile("file", "sermon.m4a", "audio/mp4", new byte[] {1, 2, 3});

    static String daysAgo(int days) {
        return ZonedDateTime.now(SermonService.SEOUL).minusDays(days).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    static Sermon failed(String id, String videoId, String churchId, String error, String createdAt) {
        return new Sermon(id, createdAt, "유튜브 · 설교", Sermon.Status.FAILED, error, null, null, videoId, churchId);
    }

    @BeforeEach
    void setUp() throws Exception {
        store = new SermonStore(data.toString());
        service = new SermonService(store, transcriber, generator, mock(StaticSite.class), alerts, gemini, data.toString(),
                Transcriber.Engine.OPENAI);
        when(transcriber.transcribe(any(), any())).thenReturn("받아쓴 설교");
        when(generator.generate("받아쓴 설교", SourceKind.TRANSCRIPT, "설교"))
                .thenReturn(new CardGenerator.Result(CARD, "test-model", 1, 1, 0.1));
    }

    @Test
    void listsOnlyRecentYoutubeDownloadFailures() {
        store.save(failed("blocked1", "AAAAAAAAAAA", "UCsky", "uvx 실행 실패 (종료 코드 1)", daysAgo(0)));
        store.save(failed("restart1", "BBBBBBBBBBB", null, "유튜브 음성을 내려받지 못했습니다", daysAgo(1)));
        store.save(failed("old", "CCCCCCCCCCC", null, "uvx 실행 실패 (종료 코드 1)", daysAgo(30)));
        store.save(failed("openai", "DDDDDDDDDDD", null, "OpenAI 오류", daysAgo(0)));
        store.save(failed("memo", null, null, "uvx 실행 실패 (종료 코드 1)", daysAgo(0)));
        // 같은 영상으로 이미 다른 설교가 완료됐으면 제외
        store.save(failed("dup", "EEEEEEEEEEE", null, "uvx 실행 실패 (종료 코드 1)", daysAgo(0)));
        store.save(new Sermon("dupDone", daysAgo(0), "유튜브", Sermon.Status.DONE, null, CARD, "m", "EEEEEEEEEEE", null));

        assertEquals(List.of("blocked1", "restart1"), service.awaitingAudio().stream().map(Sermon::id).sorted().toList());
    }

    @Test
    void resumesSameSermonAndChurchOnceOnly() throws Exception {
        store.save(failed("blocked1", "AAAAAAAAAAA", "UCsky", "uvx 실행 실패 (종료 코드 1)", daysAgo(0)));

        assertTrue(service.resumeWithAudio("blocked1", AUDIO));
        assertFalse(service.resumeWithAudio("blocked1", AUDIO), "처리 중인 설교에 두 번 붙이지 않는다");
        Sermon done = waitUntilFinished("blocked1");

        assertEquals(Sermon.Status.DONE, done.status());
        assertEquals("UCsky", done.churchId());
        assertEquals("AAAAAAAAAAA", done.videoId());
        assertEquals(CARD, done.card());
        assertEquals(1, store.all().size(), "새 설교를 만들지 않는다");
        assertFalse(service.resumeWithAudio("blocked1", AUDIO), "완료된 설교에는 붙이지 못한다");
        verify(transcriber, times(1)).transcribe(any(), any());
        assertTrue(service.awaitingAudio().isEmpty());
    }

    @Test
    void uploadedAudioThatAlsoFailsDropsOutOfTheList() throws Exception {
        store.save(failed("blocked1", "AAAAAAAAAAA", null, "uvx 실행 실패 (종료 코드 1)", daysAgo(0)));
        when(transcriber.transcribe(any(), any())).thenThrow(new java.io.IOException("받아쓰기 실패"));

        assertTrue(service.resumeWithAudio("blocked1", AUDIO));
        assertEquals(Sermon.Status.FAILED, waitUntilFinished("blocked1").status());
        assertTrue(service.awaitingAudio().isEmpty(), "매시간 같은 설교를 비용 들여 되풀이하지 않는다");
    }

    @Test
    void retriesFromSavedTranscriptAtMostThreeTimesAndAlerts() throws Exception {
        // 크레딧 소진으로 카드 생성 실패: 받아쓰기는 저장돼 있으니 카드만 다시 (받아쓰기 비용 되풀이 없음)
        store.save(failed("quota", null, null, "429 insufficient_quota", daysAgo(0)));
        java.nio.file.Files.writeString(service.workDirFor("quota").resolve("transcript.txt"), "받아쓴 설교");
        when(generator.generate("받아쓴 설교", SourceKind.TRANSCRIPT, null)).thenThrow(new IllegalStateException("429 insufficient_quota"));
        for (int i = 0; i < 5; i++) {
            service.retryFailed();
            waitUntilFinished("quota");
        }
        verify(generator, times(3)).generate("받아쓴 설교", SourceKind.TRANSCRIPT, null);
        verify(transcriber, times(0)).transcribe(any(), any());
        verify(alerts, times(3)).send(org.mockito.ArgumentMatchers.contains("카드 만들기 실패"));
        verify(alerts, times(1)).send(org.mockito.ArgumentMatchers.contains("확인이 필요해요"));

        // 서버 재시작으로 멈춘 설교는 남은 음성으로 받아쓰기부터 이어 완료
        store.save(failed("restart", "FFFFFFFFFFF", null, "서버가 다시 시작되어 처리가 중단되었습니다", daysAgo(0)));
        java.nio.file.Files.write(service.workDirFor("restart").resolve("youtube.m4a"), new byte[] {1});
        when(generator.generate("받아쓴 설교", SourceKind.TRANSCRIPT, "설교"))
                .thenReturn(new CardGenerator.Result(CARD, "test-model", 1, 1, 0.1));
        service.retryFailed();
        assertEquals(Sermon.Status.DONE, waitUntilFinished("restart").status());

        // 내려받기 실패는 Mac 몫: 다시 시도하지 않고, 3시간 넘으면 한 번만 알림
        store.save(failed("blocked", "GGGGGGGGGGG", null, "uvx 실행 실패 (종료 코드 1)", daysAgo(1)));
        service.retryFailed();
        service.retryFailed();
        assertEquals(Sermon.Status.FAILED, store.find("blocked").orElseThrow().status());
        verify(alerts, times(1)).send(org.mockito.ArgumentMatchers.contains("집 Mac"));
    }

    @Test
    void youtubeSermonUsesGeminiAndFallsBackToDownloadPath() throws Exception {
        when(gemini.enabled()).thenReturn(true);
        when(gemini.transcribe("https://www.youtube.com/watch?v=HHHHHHHHHHH")).thenReturn("받아쓴 설교");
        service.submit("g1", new SermonService.Input("https://www.youtube.com/watch?v=HHHHHHHHHHH", null, null), "유튜브 · 설교", "UCsky");
        Sermon done = waitUntilFinished("g1");
        assertEquals(Sermon.Status.DONE, done.status());
        assertEquals("받아쓴 설교", java.nio.file.Files.readString(service.workDirFor("g1").resolve("transcript.txt")));
        verify(transcriber, times(0)).transcribe(any(), any());

        // Gemini가 실패하면 예전처럼 내려받기로 넘어가고(테스트에선 내려받기 실패), 집 Mac 목록에 오른다
        when(gemini.transcribe("https://www.youtube.com/watch?v=IIIIIIIIIII")).thenThrow(new java.io.IOException("Gemini 받아쓰기 실패 (HTTP 400): private"));
        service.submit("g2", new SermonService.Input("https://www.youtube.com/watch?v=IIIIIIIIIII", null, null), "유튜브 · 설교2", null);
        assertEquals(Sermon.Status.FAILED, waitUntilFinished("g2").status());
        verify(alerts).send(org.mockito.ArgumentMatchers.contains("Gemini 받아쓰기 실패"));

        // Mac이 꺼져 있어도 다음 재시도 때 Gemini가 되면 카드가 나온다
        org.mockito.Mockito.doReturn("받아쓴 설교").when(gemini).transcribe("https://www.youtube.com/watch?v=IIIIIIIIIII");
        when(generator.generate("받아쓴 설교", SourceKind.TRANSCRIPT, "설교2"))
                .thenReturn(new CardGenerator.Result(CARD, "m", 1, 1, 0.1));
        service.retryFailed();
        assertEquals(Sermon.Status.DONE, waitUntilFinished("g2").status());
    }

    @Test
    void adminApi() throws Exception {
        store.save(failed("blocked1", "AAAAAAAAAAA", "UCsky", "uvx 실행 실패 (종료 코드 1)", daysAgo(0)));
        store.save(new Sermon("done1", daysAgo(0), "유튜브", Sermon.Status.DONE, null, CARD, "m", "ZZZZZZZZZZZ", null));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SermonController(store, service, mock(BibleText.class),
                mock(ChurchService.class), "")).build();

        mvc.perform(get("/admin/youtube-failures")).andExpect(status().isOk()).andExpect(content().json(
                "[{\"id\":\"blocked1\",\"url\":\"https://www.youtube.com/watch?v=AAAAAAAAAAA\",\"churchId\":\"UCsky\"}]"));
        mvc.perform(multipart("/admin/sermons/nope/audio").file(AUDIO)).andExpect(status().isNotFound());
        mvc.perform(multipart("/admin/sermons/done1/audio").file(AUDIO)).andExpect(status().isConflict());
        mvc.perform(multipart("/admin/sermons/blocked1/audio")
                .file(new MockMultipartFile("file", "notes.txt", "text/plain", new byte[] {1})))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/admin/sermons/blocked1/audio").file(AUDIO)).andExpect(status().isAccepted());
        waitUntilFinished("blocked1");

        assertTrue(AdminAuthFilter.isAdminRequest("GET", "/admin/youtube-failures"));
        assertTrue(AdminAuthFilter.isAdminRequest("POST", "/admin/sermons/blocked1/audio"));
    }

    private Sermon waitUntilFinished(String id) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            Sermon s = store.find(id).orElseThrow();
            if (!s.status().inProgress()) {
                return s;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("처리가 끝나지 않음");
    }
}
