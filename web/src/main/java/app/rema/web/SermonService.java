package app.rema.web;

import app.rema.core.CardGenerator;
import app.rema.core.CardPrompt.SourceKind;
import app.rema.core.Transcriber;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/** 설교 등록 → (영상 내려받기) → 받아쓰기 → 말씀 카드 생성을 백그라운드에서 처리한다. */
@Service
public class SermonService {

    public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final Logger log = LoggerFactory.getLogger(SermonService.class);

    /** 등록 방식별 입력. 셋 중 하나만 채워진다. */
    public record Input(String youtubeUrl, Path audioFile, String memo) {}

    private final SermonStore store;
    private final Transcriber transcriber;
    private final CardGenerator generator;
    private final StaticSite site;
    private final Path workDir;
    private final Transcriber.Engine engine;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public SermonService(SermonStore store, Transcriber transcriber, CardGenerator generator,
                         StaticSite site, @Value("${rema.data-dir}") String dataDir,
                         @Value("${rema.transcribe-engine}") Transcriber.Engine engine) {
        this.engine = engine;
        this.store = store;
        this.transcriber = transcriber;
        this.generator = generator;
        this.site = site;
        this.workDir = Path.of(dataDir, "work").toAbsolutePath();
    }

    public Path workDirFor(String id) throws IOException {
        return Files.createDirectories(workDir.resolve(id));
    }

    public String newId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static final Pattern VIDEO_ID = Pattern.compile("(?:v=|youtu\\.be/|shorts/)([\\w-]{11})");

    static String videoIdOf(String url) {
        if (url == null) {
            return null;
        }
        Matcher m = VIDEO_ID.matcher(url);
        return m.find() ? m.group(1) : null;
    }

    public Sermon submit(String id, Input input, String sourceLabel) {
        return submit(id, input, sourceLabel, null);
    }

    /** churchId: 카드를 받을 교회. null이면 기본 교회 */
    public Sermon submit(String id, Input input, String sourceLabel, String churchId) {
        String now = ZonedDateTime.now(SEOUL).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        Sermon sermon = new Sermon(id, now, sourceLabel, Sermon.Status.QUEUED, null, null, null,
                videoIdOf(input.youtubeUrl()), churchId);
        store.save(sermon);
        executor.submit(() -> process(sermon, input));
        return sermon;
    }

    public static Input fromUpload(MultipartFile file, Path dir) throws IOException {
        String name = file.getOriginalFilename() == null ? "audio" : Path.of(file.getOriginalFilename()).getFileName().toString();
        Path target = dir.resolve(name);
        file.transferTo(target);
        return new Input(null, target, null);
    }

    /**
     * 저장해 둔 받아쓰기(또는 메모)로 카드만 다시 만든다. 프롬프트를 고친 뒤 받아쓰기 비용 없이 다시 돌릴 때 쓴다.
     * 저장된 원문이 없으면 false.
     */
    public boolean regenerate(Sermon sermon) throws IOException {
        Path dir = workDirFor(sermon.id());
        Path transcript = dir.resolve("transcript.txt");
        Path memo = dir.resolve("memo.txt");
        Input input;
        if (Files.exists(transcript)) {
            input = new Input(null, null, null);
        } else if (Files.exists(memo)) {
            input = new Input(null, null, Files.readString(memo));
        } else {
            return false;
        }
        Sermon queued = sermon.withStatus(Sermon.Status.SUMMARIZING);
        store.save(queued);
        executor.submit(() -> {
            try {
                String text = input.memo() != null ? input.memo() : Files.readString(transcript);
                SourceKind kind = input.memo() != null ? SourceKind.MEMO : SourceKind.TRANSCRIPT;
                CardGenerator.Result result = generator.generate(text, kind);
                log.info("카드 다시 생성 {}: {}초 ({})", sermon.id(), result.seconds(), result.model());
                store.save(queued.done(result.card(), result.model()));
                site.publishQuietly();
            } catch (Exception e) {
                log.warn("설교 {} 카드 다시 생성 실패", sermon.id(), e);
                store.save(queued.failed(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            }
        });
        return true;
    }

    private void process(Sermon sermon, Input input) {
        try {
            String text;
            SourceKind kind;
            if (input.memo() != null) {
                text = input.memo();
                kind = SourceKind.MEMO;
                Files.writeString(workDirFor(sermon.id()).resolve("memo.txt"), text);
            } else {
                Path audio = input.audioFile();
                if (input.youtubeUrl() != null) {
                    store.save(sermon = sermon.withStatus(Sermon.Status.DOWNLOADING));
                    audio = Transcriber.downloadYoutubeAudio(input.youtubeUrl(), workDirFor(sermon.id()));
                }
                store.save(sermon = sermon.withStatus(Sermon.Status.TRANSCRIBING));
                text = transcriber.transcribe(audio, engine);
                Files.writeString(workDirFor(sermon.id()).resolve("transcript.txt"), text);
                kind = SourceKind.TRANSCRIPT;
            }
            store.save(sermon = sermon.withStatus(Sermon.Status.SUMMARIZING));
            CardGenerator.Result result = generator.generate(text, kind);
            log.info("카드 생성 {}: {}초, 입력 {} / 출력 {} 토큰 ({})", sermon.id(),
                    result.seconds(), result.inputTokens(), result.outputTokens(), result.model());
            store.save(sermon.done(result.card(), result.model()));
            site.publishQuietly();
        } catch (Exception e) {
            log.warn("설교 {} 처리 실패", sermon.id(), e);
            store.save(sermon.failed(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
    }
}
