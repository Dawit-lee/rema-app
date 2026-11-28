package app.rema.validation;

import app.rema.core.BibleText;
import app.rema.core.CardGenerator;
import app.rema.core.ScriptureVerifier;
import app.rema.core.CardPrompt.SourceKind;
import app.rema.core.Transcriber;
import app.rema.core.Transcriber.Engine;
import app.rema.core.WordCard;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.errors.OpenAIServiceException;
import com.openai.errors.RateLimitException;
import com.openai.errors.UnauthorizedException;
import com.openai.models.ReasoningEffort;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 설교 메모·받아쓰기·녹음 파일로 말씀 카드를 만들어 output/ 에 저장하는 검증용 프로그램.
 *
 * <pre>
 *   ./gradlew -q :validation:run --args="samples/memo-sample.txt"
 *   ./gradlew -q :validation:run --args="설교.m4a --stt openai"
 *   ./gradlew -q :validation:run --args="받아쓰기.txt --kind transcript --effort high"
 * </pre>
 */
public final class GenerateCard {

    private static final Path OUTPUT_DIR = Path.of("output");
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private record Options(List<Path> files, SourceKind kind, Engine stt, String model, String effort) {}

    private final Transcriber transcriber;
    private final CardGenerator generator;
    private final Options options;

    private GenerateCard(OpenAIClient openai, Options options) {
        this.transcriber = new Transcriber(openai);
        BibleText bible = new BibleText(BibleText.Version.RHV, OUTPUT_DIR.resolve("bible"));
        this.generator = new CardGenerator(openai, options.model(), ReasoningEffort.of(options.effort()),
                new ScriptureVerifier(bible));
        this.options = options;
    }

    public static void main(String[] args) throws Exception {
        String model = System.getenv().getOrDefault("REMA_MODEL", CardGenerator.DEFAULT_MODEL);
        Options options = parseArgs(args, model);
        if (System.getenv("OPENAI_API_KEY") == null) {
            System.err.println("OPENAI_API_KEY가 없습니다. 프로젝트 루트의 .env에 키를 넣으세요.");
            System.exit(1);
        }

        Files.createDirectories(OUTPUT_DIR);
        GenerateCard app = new GenerateCard(OpenAIOkHttpClient.fromEnv(), options);
        int failures = 0;
        for (Path file : options.files()) {
            try {
                app.process(file);
            } catch (UnauthorizedException e) {
                System.err.println("  ✗ OpenAI API 키가 잘못됐습니다. .env의 OPENAI_API_KEY를 확인하세요.");
                System.exit(1);
            } catch (RateLimitException e) {
                System.err.println("  ✗ 요청 한도 초과 또는 크레딧 부족. 잠시 후 다시 실행하거나 결제 상태를 확인하세요.");
                failures++;
            } catch (OpenAIServiceException e) {
                System.err.printf("  ✗ API 오류 %d: %s%n", e.statusCode(), e.getMessage());
                failures++;
            } catch (Exception e) {
                System.err.println("  ✗ " + e.getMessage());
                if (System.getenv("REMA_DEBUG") != null) e.printStackTrace();
                failures++;
            }
        }
        System.exit(failures == 0 ? 0 : 1);
    }

    private static Options parseArgs(String[] args, String defaultModel) {
        List<Path> files = new ArrayList<>();
        SourceKind kind = null;
        Engine stt = Engine.OPENAI;
        String model = defaultModel;
        String effort = "medium";
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--kind" -> kind = SourceKind.valueOf(args[++i].toUpperCase(Locale.ROOT));
                case "--stt" -> stt = Engine.valueOf(args[++i].toUpperCase(Locale.ROOT));
                case "--model" -> model = args[++i];
                case "--effort" -> effort = args[++i];
                default -> files.add(Path.of(args[i]).toAbsolutePath());
            }
        }
        if (files.isEmpty()) {
            System.err.println("사용법: ./gradlew -q :validation:run --args=\"<메모.txt | 받아쓰기.txt | 녹음.m4a> "
                    + "[--kind memo|transcript] [--stt openai|local] [--model ...] [--effort low|medium|high]\"");
            System.exit(1);
        }
        return new Options(files, kind, stt, model, effort);
    }

    private void process(Path file) throws Exception {
        String fileName = file.getFileName().toString();
        String name = fileName.contains(".") ? fileName.substring(0, fileName.lastIndexOf('.')) : fileName;
        System.out.println("\n▶ " + file);

        String sourceText;
        SourceKind kind;
        if (Transcriber.isAudio(file)) {
            String engine = options.stt().name().toLowerCase(Locale.ROOT);
            Path cached = OUTPUT_DIR.resolve("%s.%s.transcript.txt".formatted(name, engine));
            if (Files.exists(cached)) {
                System.out.println("  저장된 받아쓰기 사용: " + cached);
                sourceText = Files.readString(cached);
            } else {
                System.out.printf("  받아쓰는 중 (%s)...%n", engine);
                long started = System.currentTimeMillis();
                sourceText = transcriber.transcribe(file, options.stt());
                Files.writeString(cached, sourceText);
                System.out.printf("  받아쓰기 완료 %d초, %d자 → %s%n",
                        (System.currentTimeMillis() - started) / 1000, sourceText.length(), cached);
            }
            kind = SourceKind.TRANSCRIPT;
        } else {
            sourceText = Files.readString(file);
            kind = options.kind() == null ? SourceKind.MEMO : options.kind();
        }

        System.out.printf("  말씀 카드 만드는 중 (%s, effort %s)...%n", options.model(), options.effort());
        CardGenerator.Result result = generator.generate(sourceText, kind);
        WordCard card = result.card();

        List<String> issues = card.check();
        Path base = OUTPUT_DIR.resolve(name + "." + options.model());
        Files.writeString(Path.of(base + ".card.json"), JSON.writeValueAsString(card));
        Files.writeString(Path.of(base + ".card.md"), CardMarkdown.render(card, issues));

        System.out.printf("%n  ┌ %s%n  └ %s%n", card.keySentence(), String.join(", ", card.scriptureReferences()));
        System.out.printf("  %.1f초 · 입력 %d / 출력 %d 토큰 (%s)%n",
                result.seconds(), result.inputTokens(), result.outputTokens(), result.model());
        if (!issues.isEmpty()) {
            System.out.println("  ⚠️ 형식 점검: " + String.join(" / ", issues));
        }
        System.out.println("  저장: " + base + ".card.md");
    }
}
