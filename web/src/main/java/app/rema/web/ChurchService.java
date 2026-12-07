package app.rema.web;

import app.rema.web.Church.RecentVideo;
import app.rema.web.Church.Status;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 교회 등록 신청·승인과 승인된 교회들의 채널 확인.
 * 교인이 교회 유튜브 주소를 넣으면 신청이 쌓이고, 관리자가 승인한 교회만 새 설교 영상으로 카드를 만든다.
 * 주일에는 매시 정각, 그리고 서버가 켜질 때 한 번 승인된 교회 채널을 모두 확인한다.
 */
@Service
public class ChurchService {

    public static final String DEFAULT_KEYWORD = "목사";
    /** 앱과 주소에서 기본 교회(예시교회)를 가리키는 이름. 0.5 이하에서 올라온 앱이 쓴다 */
    public static final String DEFAULT_ID = "default";

    private static final Logger log = LoggerFactory.getLogger(ChurchService.class);
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private static final int RECENT_LIMIT = 30; // 동영상 15 + 라이브 15
    private static final String YOUTUBE_URL = "https?://(www\\.|m\\.)?(youtube\\.com|youtu\\.be)/\\S+";

    private final YoutubeFeed feed;
    private final SermonService sermons;
    private final SermonStore store;
    private final Path dir;
    private final int activeLimit;
    private final int perClientDaily;
    private final int pendingLimit;
    private final Map<String, Church> churches = new LinkedHashMap<>();

    // shortcut: 신청 횟수 제한은 메모리에만 둔다(서버를 다시 켜면 초기화), 남용이 실제로 보이면 파일로
    private LocalDate countingDay;
    private final Map<String, Integer> attemptsByClient = new HashMap<>();
    private final Map<String, Integer> newChurchesByClient = new HashMap<>();
    private final Set<String> countedRequests = new HashSet<>();

    public ChurchService(YoutubeFeed feed, SermonService sermons, SermonStore store,
                         @Value("${rema.data-dir}") String dataDir,
                         @Value("${rema.church-limit:10}") int activeLimit,
                         @Value("${rema.church-requests-per-day:5}") int perClientDaily,
                         @Value("${rema.church-pending-limit:100}") int pendingLimit) throws IOException {
        this.feed = feed;
        this.sermons = sermons;
        this.store = store;
        this.dir = Path.of(dataDir, "churches");
        this.activeLimit = activeLimit;
        this.perClientDaily = perClientDaily;
        this.pendingLimit = pendingLimit;
        Files.createDirectories(dir);
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                Church church = JSON.readValue(p.toFile(), Church.class);
                churches.put(church.id, church);
            }
        }
        if (churches.isEmpty()) {
            migrateChannelJson(Path.of(dataDir, "channel.json"));
        }
        churches.values().stream().filter(c -> c.primary).findFirst().ifPresent(c -> store.setPrimaryId(c.id));
    }

    /**
     * 여러 교회 전의 channel.json(교회 하나)을 기본 교회로 옮긴다. 원본은 그대로 두므로
     * 옛 버전으로 되돌려도 channel.json을 그대로 읽는다.
     */
    private void migrateChannelJson(Path old) throws IOException {
        if (!Files.exists(old)) {
            return;
        }
        JsonNode node = JSON.readTree(old.toFile());
        Church church = new Church();
        church.id = node.path("channelId").asText();
        church.url = node.path("url").asText();
        church.name = node.path("channelName").asText();
        church.keyword = node.path("keyword").asText(DEFAULT_KEYWORD);
        church.status = Status.APPROVED;
        church.primary = true;
        church.requestedAt = node.path("lastCheckedAt").asText(null);
        church.decidedAt = now();
        church.adminNote = "여러 교회 지원 전부터 쓰던 교회 (channel.json에서 옮김)";
        church.lastCheckedAt = node.path("lastCheckedAt").asText(null);
        church.lastError = node.path("lastError").isNull() ? null : node.path("lastError").asText(null);
        node.path("seenVideoIds").forEach(v -> church.seenVideoIds.add(v.asText()));
        node.path("sermonTitles").forEach(v -> church.sermonTitles.add(v.asText()));
        node.path("recent").forEach(v -> church.recent.add(JSON.convertValue(v, RecentVideo.class)));
        save(church);
        log.info("channel.json을 기본 교회 {}({})로 옮겼습니다", church.name, church.id);
    }

    private void save(Church church) {
        churches.put(church.id, church);
        try {
            JSON.writeValue(dir.resolve(church.id + ".json").toFile(), church);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** id 또는 "default"(기본 교회)로 찾는다 */
    public synchronized Optional<Church> find(String id) {
        if (DEFAULT_ID.equals(id)) {
            return churches.values().stream().filter(c -> c.primary).findFirst();
        }
        return Optional.ofNullable(churches.get(id));
    }

    /** 관리자 목록: 신청 → 보류 → 승인 → 중지 → 거절, 같은 상태는 신청 수가 많은 순 */
    public synchronized List<Church> all() {
        List<Status> order = List.of(Status.REQUESTED, Status.HELD, Status.APPROVED, Status.STOPPED, Status.REJECTED);
        return churches.values().stream()
                .sorted(Comparator.<Church>comparingInt(c -> order.indexOf(c.status))
                        .thenComparing(c -> -c.requestCount))
                .toList();
    }

    public int activeLimit() {
        return activeLimit;
    }

    public synchronized long activeCount() {
        return churches.values().stream().filter(c -> c.status == Status.APPROVED).count();
    }

    /** 같은 IP(교회·셀모임 와이파이)에서 하루에 해 볼 수 있는 신청 수. 이미 있는 교회 신청도 센다 */
    static final int ATTEMPTS_PER_DAY = 100;

    /**
     * 교인이 넣은 교회 유튜브 주소(채널·영상 모두)로 신청한다. 이미 있는 교회면 신청 수만 늘린다.
     * 같은 IP의 새 교회 신청은 하루 perClientDaily번, 모든 시도는 하루 {@link #ATTEMPTS_PER_DAY}번까지.
     * 유튜브 조회는 잠금 밖에서 해 다른 신청을 붙잡지 않는다.
     *
     * @param client 신청한 사람을 구분하는 값(IP). 횟수 제한에만 쓰고 저장하지 않는다
     */
    public Church request(String url, String contact, String client) throws IOException, InterruptedException {
        String address = url == null ? "" : url.strip();
        if (address.length() > 300 || !address.matches(YOUTUBE_URL)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "유튜브 주소(https://www.youtube.com/... 또는 https://youtu.be/...)를 넣어 주세요.");
        }
        count(attemptsByClient, client, ATTEMPTS_PER_DAY);

        String id = feed.resolveChannelId(address);
        Church fresh = null;
        if (find(id).isEmpty()) {
            synchronized (this) {
                long pending = churches.values().stream().filter(c -> c.status == Status.REQUESTED).count();
                if (pending >= pendingLimit) {
                    throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "지금은 신청이 많이 밀려 있어요. 며칠 뒤에 다시 해 주세요.");
                }
                count(newChurchesByClient, client, perClientDaily);
            }
            YoutubeFeed.Channel channel = feed.fetch(id);
            fresh = new Church();
            fresh.id = id;
            fresh.url = address;
            fresh.name = channel.name();
            fresh.subscribers = feed.subscribers(id);
            fresh.requestedAt = now();
            fresh.recentTitles = channel.videos().stream().limit(5).map(YoutubeFeed.Video::title).toList();
        }
        synchronized (this) {
            Church church = churches.get(id);
            if (church == null) { // 유튜브를 읽는 사이 같은 교회가 먼저 들어왔으면 그쪽에 더한다
                church = fresh;
                log.info("새 교회 신청: {} ({})", church.name, id);
            }
            if (countedRequests.add(client + "|" + id)) {
                church.requestCount++;
            }
            boolean undecided = church.status == Status.REQUESTED || church.status == Status.HELD;
            if (undecided && contact != null && !contact.isBlank()) {
                String c = contact.strip();
                church.contact = c.length() > 200 ? c.substring(0, 200) : c;
            }
            save(church);
            return church;
        }
    }

    /** 오늘 이 IP의 횟수를 하나 늘리고, 넘으면 429. 날이 바뀌면(한국 시간) 모든 횟수를 비운다 */
    private synchronized void count(Map<String, Integer> counts, String client, int limit) {
        LocalDate today = LocalDate.now(SermonService.SEOUL);
        if (!today.equals(countingDay)) {
            countingDay = today;
            attemptsByClient.clear();
            newChurchesByClient.clear();
            countedRequests.clear();
        }
        if (counts.merge(client, 1, Integer::sum) > limit) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "오늘은 신청을 너무 많이 하셨어요. 내일 다시 해 주세요.");
        }
    }

    /** 관리자 결정. action: approve, hold, reject, stop, keyword(구분 단어만 저장) */
    public synchronized Church decide(String id, String action, String keyword, String note) {
        Church church = Optional.ofNullable(churches.get(id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if ("approve".equals(action) && church.status != Status.APPROVED && activeCount() >= activeLimit) {
            throw new IllegalStateException("승인된 교회가 상한(" + activeLimit + "곳)에 닿았어요. rema.church-limit을 늘리거나 다른 교회를 중지해 주세요.");
        }
        if (note != null) {
            church.adminNote = note.isBlank() ? null : note.strip();
        }
        switch (action) {
            case "approve" -> {
                if (keyword != null && !keyword.isBlank()) {
                    church.keyword = keyword.strip();
                }
                church.status = Status.APPROVED;
                church.contact = null;
                startLatest(church);
            }
            case "hold" -> church.status = Status.HELD;
            case "reject" -> {
                church.status = Status.REJECTED;
                church.contact = null;
            }
            case "stop" -> church.status = Status.STOPPED;
            // 승인된 교회의 구분 단어를 바꾸고, 다음 확인 때 최근 영상을 새 단어로 다시 본다(카드는 최신 한 편만)
            case "keyword" -> {
                if (keyword == null || keyword.isBlank()) {
                    throw new IllegalArgumentException("설교 구분 단어를 적어 주세요.");
                }
                church.keyword = keyword.strip();
                church.seenVideoIds.clear();
            }
            default -> throw new IllegalArgumentException("모르는 동작: " + action);
        }
        church.decidedAt = now();
        save(church);
        log.info("교회 {}({}): {}", church.name, id, church.status);
        return church;
    }

    /** 미리보기 결과: 최근 영상 total편 중 keyword로 설교가 되는 count편, 가장 최근 설교 제목(없으면 null) */
    public record Preview(String keyword, int count, int total, String latest) {}

    /**
     * 승인·단어 저장 전에 이 단어로 최근 영상 몇 편이 설교로 잡히는지 센다.
     * 저장도, 카드 만들기도, seenVideoIds 변경도 하지 않는다. yt-dlp가 느리니 잠금 밖에서 읽는다.
     */
    public Preview preview(String id, String keyword) throws IOException, InterruptedException {
        Church church = find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String word = keyword == null || keyword.isBlank() ? church.keyword : keyword.strip();
        List<YoutubeFeed.Video> videos = feed.fetch(church.id).videos();
        List<String> found = videos.stream().map(YoutubeFeed.Video::title).filter(t -> isSermon(word, t)).toList();
        return new Preview(word, found.size(), videos.size(), found.isEmpty() ? null : found.getFirst());
    }

    /**
     * 승인할 때: 지금 올라와 있는 영상은 모두 확인한 것으로 두고 가장 최근 설교 한 편만 바로 카드로 만든다.
     * 채널을 못 읽으면 승인은 그대로 두고 오류만 남긴다(다음 확인 때 다시 본다).
     */
    private void startLatest(Church church) {
        List<RecentVideo> recent = new ArrayList<>();
        boolean started = false;
        try {
            for (YoutubeFeed.Video video : feed.fetch(church.id).videos()) {
                if (video.live()) {
                    continue; // 확인한 것으로 두지 않아 방송이 끝난 뒤 check가 다시 본다
                }
                church.seenVideoIds.add(video.videoId());
                String result;
                if (!isSermon(church.keyword, video.title())) {
                    result = "설교 아님";
                } else if (!started) {
                    church.sermonTitles.add(normalizeTitle(video.title()));
                    result = startCard(church, video);
                    started = true;
                } else {
                    church.sermonTitles.add(normalizeTitle(video.title()));
                    result = "지난 설교 (건너뜀)";
                }
                recent.add(new RecentVideo(video.videoId(), video.title(), video.publishedAt(), result));
            }
            church.recent = recent;
            church.lastError = null;
        } catch (Exception e) {
            log.warn("승인한 교회 {} 채널 읽기 실패", church.id, e);
            church.lastError = e.getMessage();
        }
        church.lastCheckedAt = now();
    }

    /**
     * 구분 단어: 쉼표(,)는 "또는", 공백은 "그리고". '-'로 시작하는 단어가 제목에 있으면 어느 경우든 설교가 아니다.
     * 예: "주일연합예배, 주일2부예배 -찬양"
     */
    static boolean isSermon(String keyword, String title) {
        boolean matched = false;
        for (String group : keyword.split(",")) {
            boolean all = true;
            boolean hasWord = false;
            for (String word : group.strip().split("\\s+")) {
                if (word.startsWith("-") && word.length() > 1) {
                    if (title.contains(word.substring(1))) {
                        return false;
                    }
                } else if (!word.isEmpty()) {
                    hasWord = true;
                    all &= title.contains(word);
                }
            }
            matched |= hasWord && all;
        }
        return matched;
    }

    /** 제목에서 교회 이름 머리말과 설교자 꼬리말, 문장부호를 빼서 같은 설교인지 비교한다. */
    static String normalizeTitle(String title) {
        String body = title.replaceFirst("^\\s*\\[[^]]*]\\s*", "");
        int dash = body.lastIndexOf(" - ");
        if (dash > 0) {
            body = body.substring(0, dash);
        }
        return body.replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** 설교는 주일에 올라오므로 주일에만 매시 정각에 확인한다(한국 시간). */
    @Scheduled(cron = "${rema.channel-check-cron:0 0 * * * SUN}", zone = "Asia/Seoul")
    public void scheduledCheck() {
        for (Church church : all()) {
            if (church.status == Status.APPROVED) {
                check(church.id);
            }
        }
    }

    /** Mac이 꺼져 있어 주일 확인을 놓쳤을 수 있으니 서버가 켜질 때 한 번 확인한다. */
    @EventListener(ApplicationReadyEvent.class)
    public void checkOnStartup() {
        scheduledCheck();
    }

    /** 이 교회 채널에 새로 올라온 영상을 확인한다. 설교이고 처음 보는 제목이면 카드를 만든다. */
    public synchronized void check(String id) {
        Church church = churches.get(id);
        if (church == null) {
            return;
        }
        List<RecentVideo> found = new ArrayList<>();
        String error = null;
        try {
            boolean started = false; // 한 번 확인에 카드는 가장 최근 설교 한 편만 (밀린 설교로 비용이 몰리지 않게)
            for (YoutubeFeed.Video video : feed.fetch(church.id).videos()) {
                if (video.live()) {
                    log.info("{} 생중계 중인 영상 {}은 끝난 뒤에 봅니다", church.name, video.videoId());
                    continue; // 확인한 것으로 두지 않아 다음 확인(매시) 때 다시 본다
                }
                if (!church.seenVideoIds.add(video.videoId())) {
                    continue;
                }
                String result;
                if (!isSermon(church.keyword, video.title())) {
                    result = "설교 아님";
                } else if (!church.sermonTitles.add(normalizeTitle(video.title()))) {
                    result = "같은 설교 다시 올림 (건너뜀)";
                } else if (started) {
                    result = "지난 설교 (건너뜀)";
                } else {
                    result = startCard(church, video);
                    started = true;
                }
                log.info("{} 새 영상 {} '{}': {}", church.name, video.videoId(), video.title(), result);
                found.add(new RecentVideo(video.videoId(), video.title(), video.publishedAt(), result));
            }
        } catch (Exception e) {
            log.warn("{} 채널 확인 실패", church.name, e);
            error = e.getMessage();
        }
        found.addAll(church.recent);
        church.recent = new ArrayList<>(found.subList(0, Math.min(RECENT_LIMIT, found.size())));
        church.lastError = error;
        church.lastCheckedAt = now();
        save(church);
    }

    /** 카드 만들기를 시작하고, 목록에 보일 결과를 돌려준다. 이미 만든 영상이면 다시 만들지 않는다. */
    private String startCard(Church church, YoutubeFeed.Video video) {
        if (store.hasVideo(video.videoId())) {
            return "이미 카드 있음";
        }
        // 기본 교회 설교는 churchId 없이 저장해, 옛 버전으로 되돌려도 그대로 보이게 한다
        sermons.submit(sermons.newId(), new SermonService.Input(video.url(), null, null),
                "유튜브 · " + video.title(), church.primary ? null : church.id);
        return "말씀 카드 만드는 중";
    }

    private static String now() {
        return ZonedDateTime.now(SermonService.SEOUL).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
