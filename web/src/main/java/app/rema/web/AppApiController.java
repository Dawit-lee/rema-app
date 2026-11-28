package app.rema.web;

import app.rema.core.WordCard;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 안드로이드 앱·위젯이 쓰는 API와 앱 설치 파일 */
@RestController
public class AppApiController {

    /** 위젯이 한 주 동안 그대로 쓸 수 있도록 카드 전체를 내려준다. 요일 계산은 폰에서 한다. */
    public record CurrentWord(String sermonId, String createdAt, String source, WordCard card, String churchId) {}

    /** 앱이 보는 교회 정보. status: REQUESTED·APPROVED·HELD·REJECTED·STOPPED */
    public record ChurchInfo(String id, String name, Church.Status status) {
        static ChurchInfo of(Church c) {
            return new ChurchInfo(c.id, c.name, c.status);
        }
    }

    public record ChurchRequest(String url, String contact) {}

    private final SermonStore store;
    private final ChurchService churches;
    private final AmenCounter amens;
    private final Path apk;

    public AppApiController(SermonStore store, ChurchService churches, AmenCounter amens,
                            @Value("${rema.data-dir}") String dataDir) {
        this.store = store;
        this.churches = churches;
        this.amens = amens;
        this.apk = Path.of(dataDir, "app", "rema.apk");
    }

    /** 기본 교회(예시교회)의 카드. 0.4·0.5 앱과 정적 사이트가 쓴다 */
    @GetMapping("/api/current")
    public ResponseEntity<CurrentWord> current() {
        return card(null);
    }

    private ResponseEntity<CurrentWord> card(String churchId) {
        String owner = churchId == null ? store.primaryId() : churchId;
        return store.current(churchId)
                .map(s -> ResponseEntity.ok(new CurrentWord(s.id(), s.createdAt(), s.source(), s.card(), owner)))
                .orElse(ResponseEntity.noContent().build());
    }

    /** 교회 유튜브 주소로 신청(이미 있으면 신청 수만 늘림)하고 지금 상태를 돌려준다 */
    @PostMapping("/api/churches")
    public ResponseEntity<?> request(@RequestBody ChurchRequest body, HttpServletRequest request) {
        String ip = request.getHeader("Cf-Connecting-Ip"); // 터널로 들어온 요청의 실제 IP
        try {
            Church church = churches.request(body.url(), body.contact(), ip != null ? ip : request.getRemoteAddr());
            return ResponseEntity.ok(ChurchInfo.of(church));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(Map.of("error", String.valueOf(e.getReason())));
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "교회 유튜브 채널을 찾지 못했어요. 주소를 다시 확인해 주세요."));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/api/churches/{id}")
    public ResponseEntity<ChurchInfo> church(@PathVariable String id) {
        return churches.find(id).map(c -> ResponseEntity.ok(ChurchInfo.of(c)))
                .orElse(ResponseEntity.notFound().build());
    }

    /** 이 교회의 이번 주 카드. 승인(또는 중지)된 교회만, 카드가 없으면 204 */
    @GetMapping("/api/churches/{id}/current")
    public ResponseEntity<CurrentWord> churchCurrent(@PathVariable String id) {
        Church church = churches.find(id).orElse(null);
        if (church == null) {
            return ResponseEntity.notFound().build();
        }
        return church.showsCards() ? card(church.primary ? null : church.id) : ResponseEntity.noContent().build();
    }

    /** 오늘(한국 시간) 이 교회 아멘 수. 0.7 앱의 오늘 탭·위젯이 쓴다 */
    @GetMapping("/api/churches/{id}/amens")
    public ResponseEntity<AmenCounter.Count> amens(@PathVariable String id) {
        return amen(id, 0);
    }

    /** 폰에서 하트를 눌렀을 때 +1. 같은 폰이 하루 한 번만 올리는 건 폰이 기억한다 */
    @PostMapping("/api/churches/{id}/amens")
    public ResponseEntity<AmenCounter.Count> addAmen(@PathVariable String id) {
        return amen(id, 1);
    }

    /** 하트를 취소했을 때 -1 */
    @DeleteMapping("/api/churches/{id}/amens")
    public ResponseEntity<AmenCounter.Count> removeAmen(@PathVariable String id) {
        return amen(id, -1);
    }

    // shortcut: 기기를 기억하지 않으니 마음먹고 POST를 반복하면 숫자를 부풀릴 수 있다, 실제로 보이면 교회별 하루 상한을 둔다
    private ResponseEntity<AmenCounter.Count> amen(String id, int delta) {
        Church church = churches.find(id).filter(Church::showsCards).orElse(null);
        if (church == null) {
            return ResponseEntity.notFound().build();
        }
        // "default"와 채널 ID가 같은 교회이므로 채널 ID로 센다
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(delta == 0 ? amens.today(church.id) : amens.add(church.id, delta));
    }

    @GetMapping("/app/rema.apk")
    public ResponseEntity<Resource> apk() {
        if (!Files.exists(apk)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.android.package-archive"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"rema.apk\"")
                // 같은 주소로 새 버전을 올리므로 Cloudflare가 옛 APK를 4시간씩 붙잡지 않게
                .cacheControl(CacheControl.noStore())
                .body(new FileSystemResource(apk));
    }
}
