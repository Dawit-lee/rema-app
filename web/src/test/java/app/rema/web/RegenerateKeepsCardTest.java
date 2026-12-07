package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import app.rema.core.CardGenerator;
import app.rema.core.Transcriber;
import app.rema.core.WordCard;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 카드 다시 만들기가 실패해도(예: OpenAI 크레딧 소진) 교인 화면의 이번 주 카드가 사라지지 않는다. OpenAI는 부르지 않는다. */
class RegenerateKeepsCardTest {

    @TempDir
    Path data;

    @Test
    void failedRegenerateKeepsTheOldCard() throws Exception {
        SermonStore store = new SermonStore(data.toString());
        CardGenerator generator = mock(CardGenerator.class);
        when(generator.generate(any(), any(), any())).thenThrow(new IllegalStateException("429: no credits"));
        SermonService service = new SermonService(store, mock(Transcriber.class), generator, mock(StaticSite.class),
                mock(Alerts.class), mock(GeminiTranscriber.class), data.toString(), Transcriber.Engine.OPENAI);
        WordCard card = new WordCard("이번 주", List.of(), "", "", "", List.of(), "", List.of(), List.of());
        Sermon done = new Sermon("s1", "2026-11-29T15:00:00+09:00", "유튜브", Sermon.Status.DONE, null, card, "m", null, null);
        store.save(done);
        Files.writeString(service.workDirFor("s1").resolve("transcript.txt"), "받아쓴 설교");

        assertTrue(service.regenerate(done));
        assertEquals("s1", store.current(null).orElseThrow().id(), "만드는 동안에도 원래 카드가 보인다");

        verify(generator, timeout(2000)).generate(any(), any(), any());
        Thread.sleep(200); // 실패 처리(저장)가 끝날 시간
        Sermon after = store.current(null).orElseThrow();
        assertEquals("s1", after.id());
        assertEquals("이번 주", after.card().sermonTitle());
    }
}
