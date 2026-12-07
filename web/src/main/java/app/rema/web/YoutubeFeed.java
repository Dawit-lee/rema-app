package app.rema.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 교회 채널의 최근 영상 목록을 yt-dlp로 읽는다.
 * 유튜브 공식 RSS(feeds/videos.xml)가 2026년 11월 이 채널에 404를 돌려줘서 바꿨다.
 * '동영상'과 '라이브' 탭을 읽으므로(설교를 라이브로만 올리는 교회가 있다) 쇼츠는 섞이지 않고,
 * lang=ko로 번역되지 않은 한국어 원제목을 받는다.
 */
@Component
public class YoutubeFeed {

    /** publishedAt: 게시일을 목록에서 알 수 없어 처음 확인한 날(yyyy-MM-dd)을 넣는다 */
    /** live: 생중계 중·예정·방금 끝나 처리 중. 끝나기 전에 받으면 앞부분만 받거나 실패한다(2026-12-06 다른교회) */
    public record Video(String videoId, String title, String publishedAt, boolean live) {
        public Video(String videoId, String title, String publishedAt) {
            this(videoId, title, publishedAt, false);
        }

        public String url() {
            return "https://www.youtube.com/watch?v=" + videoId;
        }
    }

    public record Channel(String channelId, String name, List<Video> videos) {}

    private static final Pattern CHANNEL_ID = Pattern.compile("(UC[\\w-]{22})");
    private static final int RECENT = 15;
    private static final java.util.Set<String> LIVE = java.util.Set.of("is_live", "is_upcoming", "post_live");

    /**
     * 채널 주소(@핸들, /channel/UC..., 영상 주소 모두 가능)에서 채널 ID를 찾는다.
     * 영상 정보를 열면 유튜브가 AWS IP를 "로봇 확인"으로 막으므로(2026-11-30 확인) 영상은 열지 않는다:
     * 영상 주소는 oEmbed로 채널 주소를 얻고, 채널 주소는 목록(--flat-playlist)만 읽는다.
     */
    public String resolveChannelId(String url) throws IOException, InterruptedException {
        Matcher direct = Pattern.compile("/channel/(UC[\\w-]{22})").matcher(url);
        if (direct.find()) {
            return direct.group(1);
        }
        String videoId = SermonService.videoIdOf(url);
        String channelUrl = videoId == null ? url : authorUrl(oembed(videoId));
        Matcher found = CHANNEL_ID.matcher(ytDlp("--flat-playlist", "--playlist-items", "1",
                "--print", "%(playlist_channel_id)s", channelUrl));
        if (!found.find()) {
            throw new IOException("채널을 찾지 못했습니다. 교회 유튜브 채널 주소를 확인해 주세요.");
        }
        return found.group(1);
    }

    private static String oembed(String videoId) throws IOException, InterruptedException {
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(
                        "https://www.youtube.com/oembed?format=json&url=https://www.youtube.com/watch?v=" + videoId))
                .timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("영상을 찾지 못했습니다 (oEmbed " + response.statusCode() + ")");
        }
        return response.body();
    }

    /** oEmbed 응답의 채널 주소. 유튜브 주소가 아니면 오류 */
    static String authorUrl(String oembedJson) throws IOException {
        String url = new ObjectMapper().readTree(oembedJson).path("author_url").asText("");
        if (!url.matches("https://www\\.youtube\\.com/\\S+")) {
            throw new IOException("영상의 채널을 찾지 못했습니다");
        }
        return url;
    }

    /** 탭마다 최근 영상 순. shortcut: 목록에 게시일이 없어 '동영상' 탭 다음에 '라이브' 탭을 이어 붙인다 */
    public Channel fetch(String channelId) throws IOException, InterruptedException {
        List<String[]> rows = new ArrayList<>(tab(channelId, "videos"));
        try {
            rows.addAll(tab(channelId, "streams"));
        } catch (IOException e) {
            // 라이브 탭이 없는 채널은 yt-dlp가 오류로 끝난다
        }
        if (rows.isEmpty()) {
            throw new IOException("채널 영상 목록을 읽지 못했습니다");
        }
        String today = LocalDate.now(SermonService.SEOUL).toString();
        List<Video> videos = new ArrayList<>();
        for (String[] row : rows) {
            videos.add(new Video(row[1], row[3], today, LIVE.contains(row[2])));
        }
        return new Channel(channelId, rows.getFirst()[0], videos);
    }

    private List<String[]> tab(String channelId, String tab) throws IOException, InterruptedException {
        return parse(ytDlp("--flat-playlist", "--playlist-end", String.valueOf(RECENT),
                "--print", "%(playlist_channel)s\t%(id)s\t%(live_status)s\t%(title)s",
                "https://www.youtube.com/channel/" + channelId + "/" + tab));
    }

    private static final String FOLLOWERS = "FOLLOWERS ";

    /**
     * 구독자 수. 못 읽거나 채널이 숨겼으면 null.
     * lang=ko로 읽으면 "3.19만명" 같은 한국어 표기를 yt-dlp가 숫자로 못 바꿔서 이것만 기본 언어로 읽는다.
     */
    public Long subscribers(String channelId) {
        try {
            return parseSubscribers(run(List.of("uvx", "yt-dlp", "--js-runtimes", "node", "--quiet", "--no-warnings",
                    "--flat-playlist", "--playlist-end", "1",
                    "--print", "playlist:" + FOLLOWERS + "%(channel_follower_count)s",
                    "https://www.youtube.com/channel/" + channelId + "/videos")));
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static Long parseSubscribers(String output) {
        for (String line : output.split("\n")) {
            if (line.startsWith(FOLLOWERS) && line.substring(FOLLOWERS.length()).strip().matches("\\d+")) {
                return Long.parseLong(line.substring(FOLLOWERS.length()).strip());
            }
        }
        return null;
    }

    /** "채널이름\t영상ID\t생중계상태\t제목" 줄만 골라 낸다 (yt-dlp의 경고·안내 줄은 건너뜀) */
    static List<String[]> parse(String output) {
        List<String[]> rows = new ArrayList<>();
        for (String line : output.split("\n")) {
            String[] parts = line.split("\t", 4);
            if (parts.length == 4 && parts[1].matches("[\\w-]{11}")) {
                rows.add(parts);
            }
        }
        return rows;
    }

    private static String ytDlp(String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("uvx", "yt-dlp", "--js-runtimes", "node", "--quiet",
                "--no-warnings", "--extractor-args", "youtube:lang=ko"));
        command.addAll(List.of(args));
        return run(command);
    }

    private static String run(List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.waitFor() != 0) {
            throw new IOException("yt-dlp 실행 실패 (종료 코드 %d)".formatted(process.exitValue()));
        }
        return output;
    }
}
