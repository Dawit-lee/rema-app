package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** 카드 프롬프트에 넘길 영상 제목은 채널에서 찾은 유튜브 설교에만 있다. */
class VideoTitleTest {

    private static Sermon sermon(String source, String videoId) {
        return new Sermon("s", "2026-11-29T15:00:00+09:00", source, Sermon.Status.QUEUED, null, null, null, videoId, null);
    }

    @Test
    void onlyChannelVideosHaveATitle() {
        assertEquals("[예시교회] 선한 양심을 가지라 - 홍길동 목사",
                SermonService.videoTitle(sermon("유튜브 · [예시교회] 선한 양심을 가지라 - 홍길동 목사", "EEEEEEEEEE5")));
        assertNull(SermonService.videoTitle(sermon("유튜브 · https://youtu.be/EEEEEEEEEE5", "EEEEEEEEEE5")), "손으로 넣은 주소");
        assertNull(SermonService.videoTitle(sermon("녹음 · 1129.m4a", null)));
        assertNull(SermonService.videoTitle(sermon("메모 · 오늘 설교", null)));
    }
}
