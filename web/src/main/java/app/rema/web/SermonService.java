package app.rema.web;

import app.rema.core.CardGenerator;
import app.rema.core.CardPrompt.SourceKind;
import app.rema.core.Transcriber;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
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
    private final Alerts alerts;
    private final GeminiTranscriber gemini;
    private final Path workDir;
    private final Transcriber.Engine engine;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public SermonService(SermonStore store, Transcriber transcriber, CardGenerator generator,
                         StaticSite site, Alerts alerts, GeminiTranscriber gemini, @Value("${rema.data-dir}") String dataDir,
                         @Value("${rema.transcribe-engine}") Transcriber.Engine engine) {
        this.engine = engine;
        this.store = store;
        this.transcriber = transcriber;
        this.generator = generator;
        this.site = site;
        this.alerts = alerts;
        this.gemini = gemini;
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

    /** 채널에서 찾은 유튜브 설교의 영상 제목. 손으로 넣은 주소·녹음·메모는 제목이 없어 null */
    static String videoTitle(Sermon sermon) {
        String prefix = "유튜브 · ";
        if (sermon.videoId() == null || sermon.source() == null || !sermon.source().startsWith(prefix)) {
            return null;
        }
        String title = sermon.source().substring(prefix.length()).strip();
        return title.isEmpty() || title.startsWith("http") ? null : title;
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
        // 이미 카드가 있으면 새 카드가 나올 때까지 그 카드를 그대로 보여 주고, 실패해도 지우지 않는다(교인 화면이 지난 주로 돌아가지 않게)
        boolean keepCard = sermon.status() == Sermon.Status.DONE && sermon.card() != null;
        Sermon queued = sermon.withStatus(Sermon.Status.SUMMARIZING);
        if (!keepCard) {
            store.save(queued);
        }
        executor.submit(() -> {
            try {
                String text = input.memo() != null ? input.memo() : Files.readString(transcript);
                SourceKind kind = input.memo() != null ? SourceKind.MEMO : SourceKind.TRANSCRIPT;
                CardGenerator.Result result = generator.generate(text, kind, videoTitle(sermon));
                log.info("카드 다시 생성 {}: {}초 ({})", sermon.id(), result.seconds(), result.model());
                store.save(queued.done(result.card(), result.model()));
                site.publishQuietly();
            } catch (Exception e) {
                log.warn("설교 {} 카드 다시 생성 실패{}", sermon.id(), keepCard ? " (원래 카드 유지)" : "", e);
                if (!keepCard) {
                    store.save(queued.failed(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
                }
            }
        });
        return true;
    }

    /** 음성을 받지 못해 실패한 유튜브 설교 중 이 기간 안에 등록된 것만 다른 곳의 음성을 받는다 (옛 실패를 한꺼번에 비용 들여 처리하지 않게) */
    static final java.time.Duration AUDIO_WAIT = java.time.Duration.ofDays(14);

    /**
     * 유튜브 음성 내려받기에서 실패해 음성이 필요한 설교. 집 Mac이 대신 받아 {@link #resumeWithAudio}로 올린다.
     * 오류 문구로 내려받기 단계 실패만 고르므로, 올린 음성으로도 실패하면 목록에서 빠져 같은 설교를 되풀이하지 않는다.
     */
    public List<Sermon> awaitingAudio() {
        OffsetDateTime since = OffsetDateTime.now(SEOUL).minus(AUDIO_WAIT);
        return store.all().stream().filter(s -> needsAudio(s, since)).toList();
    }

    private static boolean isDownloadError(String error) {
        return error != null && (error.startsWith("uvx ") || error.contains("유튜브 음성을 내려받지 못했습니다"));
    }

    private boolean needsAudio(Sermon s, OffsetDateTime since) {
        return s.status() == Sermon.Status.FAILED && s.videoId() != null && isDownloadError(s.error())
                && OffsetDateTime.parse(s.createdAt()).isAfter(since)
                && !store.hasVideo(s.videoId()); // 같은 영상으로 이미 카드가 있거나 만드는 중이면 제외
    }

    /**
     * 음성이 필요한 설교에 받아 온 음성 파일을 붙여, 새 설교를 만들지 않고 같은 설교(같은 교회)로 받아쓰기·카드 생성을 잇는다.
     * 그런 설교가 아니면(이미 완료·처리 중·다른 이유로 실패) false. synchronized라 같은 설교를 두 번 처리하지 않는다.
     */
    public synchronized boolean resumeWithAudio(String id, MultipartFile file) throws IOException {
        Sermon failed = store.find(id).filter(s -> needsAudio(s, OffsetDateTime.now(SEOUL).minus(AUDIO_WAIT))).orElse(null);
        if (failed == null) {
            return false;
        }
        Sermon queued = failed.withStatus(Sermon.Status.QUEUED);
        store.save(queued);
        Input input;
        try {
            input = fromUpload(file, workDirFor(id));
        } catch (IOException e) {
            store.save(failed);
            throw e;
        }
        log.info("설교 {}에 받아 온 음성으로 처리를 잇습니다", id);
        executor.submit(() -> process(queued, input));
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
            } else if (input.audioFile() == null && input.youtubeUrl() == null) { // 재시도: 저장된 받아쓰기로 카드만
                text = Files.readString(workDirFor(sermon.id()).resolve("transcript.txt"));
                kind = SourceKind.TRANSCRIPT;
            } else {
                text = input.youtubeUrl() == null ? null : transcribeWithGemini(sermon, input.youtubeUrl());
                if (text == null) {
                    Path audio = input.audioFile();
                    if (input.youtubeUrl() != null) {
                        store.save(sermon = sermon.withStatus(Sermon.Status.DOWNLOADING));
                        audio = Transcriber.downloadYoutubeAudio(input.youtubeUrl(), workDirFor(sermon.id()));
                    }
                    store.save(sermon = sermon.withStatus(Sermon.Status.TRANSCRIBING));
                    text = transcriber.transcribe(audio, engine);
                }
                Files.writeString(workDirFor(sermon.id()).resolve("transcript.txt"), text);
                kind = SourceKind.TRANSCRIPT;
            }
            store.save(sermon = sermon.withStatus(Sermon.Status.SUMMARIZING));
            CardGenerator.Result result = generator.generate(text, kind, videoTitle(sermon));
            log.info("카드 생성 {}: {}초, 입력 {} / 출력 {} 토큰 ({})", sermon.id(),
                    result.seconds(), result.inputTokens(), result.outputTokens(), result.model());
            store.save(sermon.done(result.card(), result.model()));
            site.publishQuietly();
        } catch (Exception e) {
            log.warn("설교 {} 처리 실패", sermon.id(), e);
            String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            store.save(sermon.failed(error));
            if (!isDownloadError(error)) { // 내려받기 실패는 집 Mac이 맡는다 (늦으면 retryFailed가 알림)
                int left = MAX_RETRIES - retries(sermon.id());
                alerts.send("카드 만들기 실패: " + sermon.source() + "\n" + abbreviate(error) + "\n"
                        + (left > 0 ? "1시간 안에 자동으로 다시 해 봅니다 (남은 " + left + "번)" : "자동 재시도를 다 썼어요. 확인이 필요해요")
                        + "\nhttps://rema.sarl/sermons/" + sermon.id());
            }
        }
    }

    /**
     * 유튜브 설교는 먼저 Gemini가 영상을 직접 읽어 받아쓴다. 키가 없거나 실패하면 null을 돌려
     * 예전 경로(내려받기 → AWS에서 막히면 집 Mac이 음성을 올림)로 넘어가게 한다.
     */
    private String transcribeWithGemini(Sermon sermon, String url) {
        if (!gemini.enabled()) {
            return null;
        }
        store.save(sermon.withStatus(Sermon.Status.TRANSCRIBING));
        try {
            long start = System.nanoTime();
            String text = gemini.transcribe(url);
            log.info("Gemini 받아쓰기 {}: {}초, {}자", sermon.id(), (System.nanoTime() - start) / 1_000_000_000, text.length());
            return text;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("설교 {} Gemini 받아쓰기 실패, 내려받기로 넘어갑니다", sermon.id(), e);
            alerts.send("Gemini 받아쓰기 실패, 집 Mac 경로로 넘깁니다: " + sermon.source() + "\n" + abbreviate(String.valueOf(e.getMessage())));
            return null;
        }
    }

    static final int MAX_RETRIES = 3;
    /** 이 기간 안에 등록된 설교만 다시 시도하고, Mac이 음성을 이만큼 못 올리면 알린다 */
    static final java.time.Duration RETRY_WINDOW = java.time.Duration.ofDays(2);
    static final java.time.Duration AUDIO_LATE = java.time.Duration.ofHours(3);

    /**
     * 실패한 설교를 다시 시도한다(OpenAI 크레딧 소진·서버 재시작 등). 설교마다 최대 {@link #MAX_RETRIES}번.
     * 받아쓰기가 저장돼 있으면 카드만, 음성이 있으면 받아쓰기부터 다시 해 비용을 되풀이하지 않는다.
     * 내려받기 실패는 Gemini로 다시 해 보고, 키가 없거나 횟수를 다 쓰면 집 Mac 몫이라 오래 안 올라올 때 한 번 알린다.
     */
    @org.springframework.scheduling.annotation.Scheduled(cron = "${rema.retry-cron:0 30 * * * *}", zone = "Asia/Seoul")
    public void retryFailed() {
        OffsetDateTime now = OffsetDateTime.now(SEOUL);
        for (Sermon s : store.all()) {
            try {
                if (s.status() != Sermon.Status.FAILED || !OffsetDateTime.parse(s.createdAt()).isAfter(now.minus(RETRY_WINDOW))) {
                    continue;
                }
                boolean geminiLeft = gemini.enabled() && retries(s.id()) < MAX_RETRIES;
                if (needsAudio(s, now.minus(AUDIO_WAIT)) && !geminiLeft) {
                    Path marker = workDirFor(s.id()).resolve("audio-late-alerted");
                    if (OffsetDateTime.parse(s.createdAt()).isBefore(now.minus(AUDIO_LATE)) && !Files.exists(marker)) {
                        Files.writeString(marker, now.toString());
                        alerts.send("집 Mac이 3시간 넘게 유튜브 음성을 올리지 않았어요(꺼져 있나요?): " + s.source()
                                + "\nMac에서 scripts/fetch-failed-youtube.sh 를 돌리면 이어집니다");
                    }
                } else if (s.videoId() == null || !store.hasVideo(s.videoId())) {
                    retry(s);
                }
            } catch (Exception e) {
                log.warn("설교 {} 다시 시도 준비 실패", s.id(), e);
            }
        }
    }

    private synchronized void retry(Sermon failed) throws IOException {
        Path dir = workDirFor(failed.id());
        int done = retries(failed.id());
        if (done >= MAX_RETRIES || store.find(failed.id()).map(Sermon::status).orElse(null) != Sermon.Status.FAILED) {
            return;
        }
        Input input;
        if (Files.exists(dir.resolve("transcript.txt"))) {
            input = new Input(null, null, null);
        } else if (Files.exists(dir.resolve("memo.txt"))) {
            input = new Input(null, null, Files.readString(dir.resolve("memo.txt")));
        } else {
            Path audio;
            try (var files = Files.list(dir)) {
                audio = files.filter(Transcriber::isAudio).findFirst().orElse(null);
            }
            String url = failed.videoId() == null ? null : "https://www.youtube.com/watch?v=" + failed.videoId();
            if (audio == null && url == null) {
                return; // 다시 할 재료가 없다
            }
            input = new Input(audio == null ? url : null, audio, null);
        }
        Files.writeString(dir.resolve("retries"), String.valueOf(done + 1));
        log.info("설교 {} 다시 시도 {}/{}", failed.id(), done + 1, MAX_RETRIES);
        Sermon queued = failed.withStatus(Sermon.Status.QUEUED);
        store.save(queued);
        executor.submit(() -> process(queued, input));
    }

    private int retries(String id) {
        try {
            Path file = workDir.resolve(id).resolve("retries");
            return Files.exists(file) ? Integer.parseInt(Files.readString(file).strip()) : 0;
        } catch (IOException | NumberFormatException e) {
            return MAX_RETRIES;
        }
    }

    private static String abbreviate(String text) {
        return text.length() > 300 ? text.substring(0, 300) + "…" : text;
    }
}
