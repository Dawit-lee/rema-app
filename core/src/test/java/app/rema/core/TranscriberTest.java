package app.rema.core;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class TranscriberTest {

    private static final Path SAMPLE = Path.of("../validation/samples/tts-sermon-sample.m4a");

    @Test
    void localFailsClearlyWithoutModel() {
        Path missing = Path.of("no-such-model.bin");
        IOException e = assertThrows(IOException.class, () -> Transcriber.transcribeLocal(SAMPLE, missing));
        assertTrue(e.getMessage().contains("no-such-model.bin"), e.getMessage());
    }

    /** 모델과 whisper-cli가 있는 Mac에서만 돈다(CI에서는 건너뜀). */
    @Test
    void localTranscribesSample() throws Exception {
        assumeTrue(Files.isRegularFile(Transcriber.LOCAL_MODEL) && Files.isRegularFile(SAMPLE));
        assumeTrue(onPath("whisper-cli") && onPath("ffmpeg"));
        String text = Transcriber.transcribeLocal(SAMPLE, Transcriber.LOCAL_MODEL);
        assertTrue(text.matches("(?s).*[가-힣]{2,}.*"), text);
    }

    private static boolean onPath(String tool) {
        for (String dir : System.getenv("PATH").split(":")) {
            if (Files.isExecutable(Path.of(dir, tool))) {
                return true;
            }
        }
        return false;
    }
}
