package app.rema.web;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 공개 화면(홈·완료된 설교·앱 설치·개인정보처리방침·/api/current)을 정적 파일로 내보내고
 * 배포 스크립트(Cloudflare Pages)를 부른다. Mac이 꺼져 있어도 공개 화면은 Pages에서 보인다.
 * 화면은 이 서버에 직접 요청해 받으므로 Thymeleaf 템플릿과 정적 자원 해시 주소가 그대로 쓰인다.
 */
@RestController
public class StaticSite {

    private static final Logger log = LoggerFactory.getLogger(StaticSite.class);

    /** 정적 사이트에는 관리자 화면이 없으니 관리자 메뉴·링크를 감춘다 */
    static final String HIDE_ADMIN = "<style>[data-admin]{display:none!important}</style>";

    private static final Pattern LOCAL_ASSET = Pattern.compile("(?:href|src)=\"(/[^\"?#]+\\.(?:css|svg|png|ico|js))\"");

    private static final String HEADERS = """
            /api/current
              Content-Type: application/json; charset=utf-8
              Cache-Control: no-cache
            /app/rema.apk
              Content-Type: application/vnd.android.package-archive
              Content-Disposition: attachment; filename="rema.apk"
            """;

    private final SermonStore store;
    private final Environment env;
    private final Path dir;
    private final Path apk;
    private final String deployCommand;
    private final HttpClient http = HttpClient.newHttpClient();

    public StaticSite(SermonStore store, Environment env,
                      @Value("${rema.data-dir}") String dataDir,
                      @Value("${rema.site-deploy:}") String deployCommand) {
        this.store = store;
        this.env = env;
        this.dir = Path.of(dataDir, "site").toAbsolutePath();
        this.apk = Path.of(dataDir, "app", "rema.apk");
        this.deployCommand = deployCommand;
    }

    /** 수동 내보내기·배포 (관리자). scripts/publish-site.sh가 부른다 */
    @PostMapping("/site/publish")
    public ResponseEntity<String> publishNow() throws Exception {
        publish();
        return ResponseEntity.ok("내보냄: " + dir + "\n");
    }

    /** 카드가 완성될 때 부른다. 실패해도 카드 처리는 그대로 둔다 */
    public void publishQuietly() {
        try {
            publish();
        } catch (Exception e) {
            log.warn("정적 사이트 내보내기·배포 실패", e);
        }
    }

    public synchronized void publish() throws IOException, InterruptedException {
        String base = "http://127.0.0.1:" + env.getProperty("local.server.port", "8080");
        FileSystemUtils.deleteRecursively(dir);
        Files.createDirectories(dir);

        Set<String> assets = new LinkedHashSet<>();
        assets.addAll(page(base, "/", "index.html"));
        assets.addAll(page(base, "/app", "app.html"));
        assets.addAll(page(base, "/privacy", "privacy.html"));
        for (Sermon s : store.of(null)) { // 기본 교회만
            if (s.status() == Sermon.Status.DONE) {
                assets.addAll(page(base, "/sermons/" + s.id(), "sermons/" + s.id() + ".html"));
            }
        }
        for (String asset : assets) {
            write(asset.substring(1), get(base + asset).body());
        }
        HttpResponse<byte[]> current = get(base + "/api/current");
        if (current.statusCode() == 200) { // 카드가 없으면(204) 파일도 없다
            write("api/current", current.body());
        }
        if (Files.exists(apk)) {
            Files.createDirectories(dir.resolve("app"));
            Files.copy(apk, dir.resolve("app/rema.apk"));
        }
        write("_headers", HEADERS.getBytes(StandardCharsets.UTF_8));
        log.info("정적 사이트 내보냄: {}", dir);
        deploy();
    }

    /** 화면 하나를 받아 관리자 메뉴를 감춘 뒤 저장하고, 화면이 쓰는 이 서버의 정적 자원 주소를 돌려준다 */
    private Set<String> page(String base, String path, String file) throws IOException, InterruptedException {
        String html = new String(get(base + path).body(), StandardCharsets.UTF_8);
        write(file, forStaticSite(html).getBytes(StandardCharsets.UTF_8));
        return localAssets(html);
    }

    static String forStaticSite(String html) {
        return html.replaceFirst("</head>", HIDE_ADMIN + "</head>");
    }

    static Set<String> localAssets(String html) {
        Set<String> found = new LinkedHashSet<>();
        Matcher m = LOCAL_ASSET.matcher(html);
        while (m.find()) {
            found.add(m.group(1));
        }
        return found;
    }

    private HttpResponse<byte[]> get(String url) throws IOException, InterruptedException {
        HttpResponse<byte[]> response = http.send(HttpRequest.newBuilder(URI.create(url)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200 && response.statusCode() != 204) {
            throw new IOException(url + " → " + response.statusCode());
        }
        return response;
    }

    private void write(String file, byte[] body) throws IOException {
        Path target = dir.resolve(file);
        Files.createDirectories(target.getParent());
        Files.write(target, body);
    }

    /** rema.site-deploy가 비어 있으면 내보내기만 한다 */
    private void deploy() throws IOException, InterruptedException {
        if (deployCommand.isBlank()) {
            return;
        }
        int exit = new ProcessBuilder(deployCommand, dir.toString()).inheritIO().start().waitFor();
        if (exit != 0) {
            throw new IOException("배포 스크립트 실패 (종료 코드 " + exit + ")");
        }
    }
}
