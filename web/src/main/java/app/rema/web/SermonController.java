package app.rema.web;

import app.rema.core.BibleText;
import app.rema.core.Transcriber;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Controller
public class SermonController {

    private final SermonStore store;
    private final SermonService service;
    private final BibleText bible;
    private final ChurchService churches;
    private final String contactEmail;

    public SermonController(SermonStore store, SermonService service, BibleText bible, ChurchService churches,
                            @Value("${rema.contact-email:}") String contactEmail) {
        this.churches = churches;
        this.contactEmail = contactEmail;
        this.store = store;
        this.service = service;
        this.bible = bible;
    }

    /** 오늘 요일은 페이지 JS가 폰 시계로 계산한다 (정적 사이트에서도 맞도록) */
    private void addBibleVersion(Model model) {
        model.addAttribute("bibleVersion", bible.version().label());
    }

    /** 카드 본문이 여러 절이면 절마다 나눠 보이도록 (저장된 카드는 그대로) */
    private void addQuoteVerses(Model model, Sermon sermon) {
        if (sermon != null && sermon.card() != null && !sermon.card().scriptureReferences().isEmpty()) {
            model.addAttribute("quoteVerses", bible.quoteVerses(
                    sermon.card().scriptureReferences().get(0), sermon.card().scriptureQuote()));
        }
    }

    /** 기본 교회(예시교회) 홈. 옛 앱·브라우저·정적 사이트가 본다 */
    @GetMapping("/")
    public String home(Model model) {
        return home(model, churches.find(ChurchService.DEFAULT_ID).orElse(null), null);
    }

    /** 교회별 홈 (앱 0.6). 승인된 교회는 카드, 신청·보류·거절은 상태 안내 */
    @GetMapping("/c/{id}")
    public String church(@PathVariable String id, Model model) {
        Church church = churches.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!church.showsCards()) {
            model.addAttribute("church", church);
            return "church-status";
        }
        return home(model, church, church.primary ? null : church.id);
    }

    private String home(Model model, Church church, String churchId) {
        addBibleVersion(model);
        Sermon current = store.current(churchId).orElse(null);
        model.addAttribute("church", church);
        model.addAttribute("contactEmail", contactEmail);
        model.addAttribute("current", current);
        addQuoteVerses(model, current);
        List<Sermon> sermons = store.of(churchId);
        model.addAttribute("sermons", sermons);
        // 기간별 테마: 이번 주 카드의 날짜로 화면 색·그림을, 지난 말씀은 주마다 그 주 그림을
        model.addAttribute("theme", current == null ? Theme.SPROUT : Theme.of(current));
        model.addAttribute("themes", sermons.stream().collect(Collectors.toMap(Sermon::id, Theme::of, (a, b) -> a)));
        return "home";
    }

    @GetMapping("/app")
    public String app() {
        return "app";
    }

    /** 플레이스토어 등록에 필요한 개인정보처리방침 */
    @GetMapping("/privacy")
    public String privacy(@Value("${rema.contact-email:}") String contactEmail, Model model) {
        model.addAttribute("contactEmail", contactEmail);
        return "privacy";
    }

    @GetMapping("/new")
    public String newSermon() {
        return "new";
    }

    @PostMapping("/sermons")
    public String create(@RequestParam(required = false) String youtubeUrl,
                         @RequestParam(required = false) MultipartFile file,
                         @RequestParam(required = false) String memo,
                         Model model) throws IOException {
        String id = service.newId();
        SermonService.Input input;
        String source;
        if (youtubeUrl != null && !youtubeUrl.isBlank()) {
            String url = youtubeUrl.strip();
            if (!url.matches("https://(www\\.|m\\.)?(youtube\\.com|youtu\\.be)/\\S+")) {
                return badInput(model, "유튜브 주소(https://www.youtube.com/... 또는 https://youtu.be/...)를 넣어 주세요.");
            }
            input = new SermonService.Input(url, null, null);
            source = "유튜브 · " + url;
        } else if (file != null && !file.isEmpty()) {
            if (!Transcriber.isAudio(Path.of(String.valueOf(file.getOriginalFilename())))) {
                return badInput(model, "녹음 파일(m4a, mp3, wav 등)을 올려 주세요.");
            }
            input = SermonService.fromUpload(file, service.workDirFor(id));
            source = "녹음 · " + file.getOriginalFilename();
        } else if (memo != null && !memo.isBlank()) {
            input = new SermonService.Input(null, null, memo.strip());
            String firstLine = memo.strip().lines().findFirst().orElse("");
            source = "메모 · " + (firstLine.length() > 30 ? firstLine.substring(0, 30) + "…" : firstLine);
        } else {
            return badInput(model, "유튜브 링크, 녹음 파일, 메모 중 하나를 넣어 주세요.");
        }
        service.submit(id, input, source);
        return "redirect:/sermons/" + id;
    }

    private String badInput(Model model, String message) {
        model.addAttribute("error", message);
        return "new";
    }

    @PostMapping("/sermons/{id}/regenerate")
    public String regenerate(@PathVariable String id) throws IOException {
        Sermon sermon = store.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!sermon.status().inProgress()) {
            service.regenerate(sermon);
        }
        return "redirect:/sermons/" + id;
    }

    /** 유튜브 음성을 받지 못해 멈춘 설교 (관리자, 집 Mac의 scripts/fetch-failed-youtube.sh가 씀) */
    @GetMapping("/admin/youtube-failures")
    @ResponseBody
    public List<Map<String, String>> youtubeFailures() {
        return service.awaitingAudio().stream().map(s -> Map.of(
                "id", s.id(),
                "url", "https://www.youtube.com/watch?v=" + s.videoId(),
                "churchId", s.churchId() == null ? "" : s.churchId())).toList();
    }

    /** 위 설교에 음성 파일을 붙여 같은 설교로 처리를 잇는다. 없는 설교 404, 붙일 수 없는 설교 409 */
    @PostMapping("/admin/sermons/{id}/audio")
    @ResponseBody
    public ResponseEntity<Map<String, String>> attachAudio(@PathVariable String id, @RequestParam MultipartFile file)
            throws IOException {
        if (store.find(id).isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "없는 설교입니다"));
        }
        if (file.isEmpty() || !Transcriber.isAudio(Path.of(String.valueOf(file.getOriginalFilename())))) {
            return ResponseEntity.badRequest().body(Map.of("error", "녹음 파일(m4a, mp3, wav 등)을 올려 주세요"));
        }
        if (!service.resumeWithAudio(id, file)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "음성을 기다리는 설교가 아닙니다"));
        }
        return ResponseEntity.accepted().body(Map.of("id", id, "status", "QUEUED"));
    }

    @GetMapping("/sermons/{id}")
    public String sermon(@PathVariable String id, Model model) {
        Sermon sermon = store.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        addBibleVersion(model);
        model.addAttribute("sermon", sermon);
        model.addAttribute("theme", Theme.of(sermon));
        addQuoteVerses(model, sermon);
        model.addAttribute("steps", Sermon.Status.values());
        return "sermon";
    }
}
