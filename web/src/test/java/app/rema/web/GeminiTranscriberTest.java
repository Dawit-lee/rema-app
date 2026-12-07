package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;

class GeminiTranscriberTest {

    @Test
    void asksForCheapVideoReading() {
        String body = GeminiTranscriber.requestBody("https://www.youtube.com/watch?v=CCCCCCCCCC3");
        assertTrue(body.contains("\"file_uri\":\"https://www.youtube.com/watch?v=CCCCCCCCCC3\""));
        assertTrue(body.contains("\"fps\":0.05"));
        assertTrue(body.contains("MEDIA_RESOLUTION_LOW"));
        assertTrue(body.contains("\"thinkingLevel\":\"low\""));
    }

    @Test
    void readsTextOnlyWhenFinished() throws Exception {
        assertEquals("가나다", GeminiTranscriber.parse(200,
                "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\"가나\"},{\"text\":\"다\\n\"}]}}]}"));
        assertThrows(IOException.class, () -> GeminiTranscriber.parse(200,
                "{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[{\"text\":\"앞부분만\"}]}}]}"));
        assertThrows(IOException.class, () -> GeminiTranscriber.parse(200, "{\"candidates\":[]}"));
        IOException error = assertThrows(IOException.class, () -> GeminiTranscriber.parse(400, "{\"error\":{\"message\":\"Video is private\"}}"));
        assertTrue(error.getMessage().contains("Video is private"));
    }
}
