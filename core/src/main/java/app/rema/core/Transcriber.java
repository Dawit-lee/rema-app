package app.rema.core;

import com.openai.client.OpenAIClient;
import com.openai.models.audio.AudioModel;
import com.openai.models.audio.transcriptions.TranscriptionCreateParams;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * 설교 녹음 → 텍스트. 검증 단계에서 음성 인식 엔진을 비교할 수 있도록 엔진별로 나눠 둔다.
 * <ul>
 *   <li>OPENAI: OpenAI gpt-4o-transcribe API. OPENAI_API_KEY 필요</li>
 *   <li>LOCAL: 이 Mac에서 whisper.cpp(large-v3-turbo)를 실행. 키 필요 없음, 모델(약 1.6GB)을 미리 받아 둬야 함</li>
 * </ul>
 */
public final class Transcriber {

    public enum Engine { OPENAI, LOCAL }

    private static final List<String> AUDIO_EXTENSIONS =
            List.of(".m4a", ".mp3", ".wav", ".aac", ".mp4", ".webm", ".ogg", ".flac");

    private final OpenAIClient openai;

    public Transcriber(OpenAIClient openai) {
        this.openai = openai;
    }

    public static boolean isAudio(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return AUDIO_EXTENSIONS.stream().anyMatch(name::endsWith);
    }

    public String transcribe(Path file, Engine engine) throws IOException, InterruptedException {
        return switch (engine) {
            case OPENAI -> transcribeOpenAi(file);
            case LOCAL -> transcribeLocal(file);
        };
    }

    /**
     * 유튜브 영상의 음성만 내려받는다. 유튜브 약관상 회색지대라 개인 검증용으로만 쓰고,
     * 정식 앱에서는 이 방식을 쓰지 않는다 (기획서 리스크 항목 참고).
     */
    public static Path downloadYoutubeAudio(String url, Path dir) throws IOException, InterruptedException {
        Files.createDirectories(dir);
        run("uvx", "yt-dlp", "--js-runtimes", "node", "--no-playlist", "--quiet",
                "-f", "bestaudio[ext=m4a]/bestaudio",
                "-o", dir.resolve("youtube.%(ext)s").toString(), url);
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> p.getFileName().toString().startsWith("youtube.")).findFirst()
                    .orElseThrow(() -> new IOException("유튜브 음성을 내려받지 못했습니다"));
        }
    }

    private static void run(String... command) throws IOException, InterruptedException {
        int code = new ProcessBuilder(command).inheritIO().start().waitFor();
        if (code != 0) {
            throw new IOException("%s 실행 실패 (종료 코드 %d)".formatted(command[0], code));
        }
    }

    // API 업로드 한도(25MB)를 피하려고 10분 단위 모노 mp3 조각으로 나눈 뒤 순서대로 받아쓴다.
    private String transcribeOpenAi(Path file) throws IOException, InterruptedException {
        Path chunkDir = Files.createTempDirectory("rema-chunks-");
        run("ffmpeg", "-loglevel", "error", "-i", file.toString(),
                "-ac", "1", "-ar", "16000", "-b:a", "64k",
                "-f", "segment", "-segment_time", "600",
                chunkDir.resolve("part-%03d.mp3").toString());

        List<Path> parts;
        try (Stream<Path> files = Files.list(chunkDir)) {
            parts = files.filter(p -> p.toString().endsWith(".mp3")).sorted().toList();
        }
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            System.out.printf("  조각 %d/%d 받아쓰는 중...%n", i + 1, parts.size());
            TranscriptionCreateParams params = TranscriptionCreateParams.builder()
                    .file(parts.get(i))
                    .model(AudioModel.GPT_4O_TRANSCRIBE)
                    .language("ko")
                    .build();
            texts.add(openai.audio().transcriptions().create(params).asTranscription().text());
        }
        return String.join("\n", texts);
    }

    /** 로컬 모델 파일. 없으면 README의 '로컬 받아쓰기' 절대로 받는다(약 1.6GB). */
    static final Path LOCAL_MODEL =
            Path.of(System.getProperty("user.home"), ".cache", "whisper.cpp", "ggml-large-v3-turbo.bin");

    // 힌트 없이는 "출애굽기→수료국기", "시내산→신해산"처럼 고유명사가 틀린다. 설교 내내 유지(--carry-initial-prompt)해야 효과가 있다.
    private static final String LOCAL_PROMPT = "교회 주일 설교입니다. 출애굽기, 민수기, 신명기, 시편, 마태복음, 요한복음, "
            + "로마서, 디모데전서. 이스라엘 자손, 온 회중, 애굽, 모세와 아론, 시내산, 광야, 만나와 메추라기, "
            + "일용할 양식, 주기도문, 안식일.";

    private String transcribeLocal(Path file) throws IOException, InterruptedException {
        return transcribeLocal(file, LOCAL_MODEL);
    }

    // whisper.cpp(brew install whisper-cpp)는 16kHz 모노 wav만 확실히 읽으므로 ffmpeg로 먼저 바꾼다.
    static String transcribeLocal(Path file, Path model) throws IOException, InterruptedException {
        if (!Files.isRegularFile(model)) {
            throw new IOException("로컬 받아쓰기 모델이 없습니다: " + model);
        }
        Path dir = Files.createTempDirectory("rema-stt-");
        Path wav = dir.resolve("audio.wav");
        try {
            run("ffmpeg", "-loglevel", "error", "-i", file.toString(), "-ac", "1", "-ar", "16000", wav.toString());
            // 받아쓴 글이 표준 출력으로도 나오므로 서버 로그에 쌓이지 않게 버린다.
            int code = new ProcessBuilder("whisper-cli", "-m", model.toString(), "-l", "ko", "-f", wav.toString(),
                    "-otxt", "-of", dir.resolve("out").toString(), "-np",
                    "--prompt", LOCAL_PROMPT, "--carry-initial-prompt")
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.INHERIT).start().waitFor();
            if (code != 0) {
                throw new IOException("whisper-cli 실행 실패 (종료 코드 %d)".formatted(code));
            }
            return Files.readString(dir.resolve("out.txt")).strip();
        } finally {
            Files.deleteIfExists(wav); // 30분 설교가 60MB
        }
    }
}
