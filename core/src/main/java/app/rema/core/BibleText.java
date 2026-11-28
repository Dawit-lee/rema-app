package app.rema.core;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 성경 본문을 장 단위로 가져온다. 출처는 holybible.or.kr(robots.txt 전체 허용)이고,
 * 한 번 받은 장은 cacheDir에 저장해 다시 요청하지 않는다.
 *
 * <p>번역본: GAE = 개역개정(대한성서공회 저작권, 개인 사용), RHV = 개역한글(저작권 만료로 알려짐).
 * 공개 배포 전에는 대한성서공회 사용 허락을 받거나 개역한글을 쓴다.
 */
public final class BibleText {

    public enum Version {
        GAE("개역개정"), RHV("개역한글");

        private final String label;

        Version(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private static final Pattern VERSE = Pattern.compile("<font class=tk4l>(.*?)</font>", Pattern.DOTALL);
    private static final Charset EUC_KR = Charset.forName("x-windows-949");

    private final Version version;
    private final Path cacheDir;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public BibleText(Version version, Path cacheDir) {
        this.version = version;
        this.cacheDir = cacheDir.resolve(version.name());
    }

    public Version version() {
        return version;
    }

    /** 장의 절 목록 (index 0 = 1절). 없는 장이면 빈 목록 */
    public List<String> chapter(int book, int chapter) throws IOException, InterruptedException {
        Path cached = cacheDir.resolve(book + "-" + chapter + ".txt");
        if (Files.exists(cached)) {
            return Files.readAllLines(cached, StandardCharsets.UTF_8);
        }
        String url = "http://m.holybible.or.kr/mobile/B_%s/cgi/bibleftxt.php?VR=%s&VL=%d&CN=%d&CV=99"
                .formatted(version.name(), version.name(), book, chapter);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "Rema/0.3 (personal sermon app)")
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("성경 본문을 가져오지 못했습니다 (HTTP %d)".formatted(response.statusCode()));
        }
        List<String> verses = parse(new String(response.body(), EUC_KR));
        if (!verses.isEmpty()) {
            Files.createDirectories(cacheDir);
            Files.write(cached, verses, StandardCharsets.UTF_8);
        }
        return verses;
    }

    static List<String> parse(String html) {
        List<String> verses = new ArrayList<>();
        Matcher m = VERSE.matcher(html);
        while (m.find()) {
            String text = m.group(1)
                    .replaceAll("<[^>]+>", "")
                    .replace("&nbsp;", " ")
                    .replaceAll("\\s+", " ")
                    .strip();
            verses.add(text);
        }
        return verses;
    }

    /** 절 번호와 본문 한 절 */
    public record Verse(int number, String text) {}

    /** 장절의 절 목록. 장 전체면 모든 절. 없는 절이면 빈 목록 */
    public List<Verse> verses(BibleReference ref) throws IOException, InterruptedException {
        List<String> chapter = chapter(ref.book(), ref.chapter());
        int from = ref.wholeChapter() ? 1 : ref.verseFrom();
        int to = ref.wholeChapter() ? chapter.size() : ref.verseTo();
        if (chapter.isEmpty() || from > chapter.size() || to > chapter.size()) {
            return List.of();
        }
        List<Verse> verses = new ArrayList<>();
        for (int n = from; n <= to; n++) {
            verses.add(new Verse(n, chapter.get(n - 1)));
        }
        return verses;
    }

    /** 장절의 본문. 범위면 절을 이어 붙인다. 없는 절이면 빈 문자열 */
    public String text(BibleReference ref) throws IOException, InterruptedException {
        return String.join(" ", verses(ref).stream().map(Verse::text).toList());
    }

    /**
     * 카드에 저장된 인용 본문(절을 공백으로 이어 붙인 것)을 화면에서 절마다 나눠 보이도록 되돌린다.
     * 저장 형식은 그대로 두고, 공식 본문과 글자까지 같을 때만 나눈다. 두 절 이상이 아니거나 다르면 빈 목록.
     */
    public List<Verse> quoteVerses(String reference, String quote) {
        if (reference == null || quote == null || quote.isBlank()) {
            return List.of();
        }
        try {
            BibleReference ref = BibleReference.parse(reference).orElse(null);
            if (ref == null) {
                return List.of();
            }
            List<Verse> verses = verses(ref);
            boolean same = String.join(" ", verses.stream().map(Verse::text).toList()).equals(quote);
            return same && verses.size() > 1 ? verses : List.of();
        } catch (IOException e) {
            return List.of(); // 화면은 이어 붙인 본문으로 그대로 보여 준다
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        }
    }
}
