package app.rema.web;

import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 교회 주소 입력 화면(앱 0.6)과 관리자 교회 승인 화면 */
@Controller
public class ChurchController {

    private final ChurchService churches;

    public ChurchController(ChurchService churches) {
        this.churches = churches;
    }

    /** 우리 교회 유튜브 주소를 넣는 화면. 신청은 페이지 JS가 POST /api/churches로 한다 */
    @GetMapping("/start")
    public String start() {
        return "start";
    }

    /** 여러 교회 전의 교회 채널 화면은 관리자 교회 목록으로 옮겼다 */
    @GetMapping("/channel")
    public String channel() {
        return "redirect:/admin/churches";
    }

    @GetMapping("/admin/churches")
    public String list(Model model) {
        model.addAttribute("churches", churches.all());
        model.addAttribute("activeCount", churches.activeCount());
        model.addAttribute("activeLimit", churches.activeLimit());
        model.addAttribute("defaultKeyword", ChurchService.DEFAULT_KEYWORD);
        return "admin-churches";
    }

    /** 주보용 QR (SVG). 승인된 교회만, 나머지는 404 */
    @GetMapping(value = "/admin/churches/{id}/qr.svg", produces = "image/svg+xml;charset=UTF-8")
    @ResponseBody
    public String qr(@PathVariable String id) {
        Church church = churches.find(id)
                .filter(c -> c.status == Church.Status.APPROVED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return ChurchQr.svg(church);
    }

    /** action: approve(승인, keyword 사용), hold(보류), reject(거절), stop(중지), check(지금 확인), preview(저장 없이 단어 미리보기) */
    @PostMapping("/admin/churches/{id}")
    public String decide(@PathVariable String id, @RequestParam String action,
                         @RequestParam(required = false) String keyword,
                         @RequestParam(required = false) String note, RedirectAttributes redirect) {
        try {
            if ("preview".equals(action)) {
                redirect.addFlashAttribute("preview", churches.preview(id, keyword));
                redirect.addFlashAttribute("previewId", id);
            } else if ("check".equals(action)) {
                churches.check(id);
            } else {
                churches.decide(id, action, keyword, note);
            }
        } catch (IllegalStateException | IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        } catch (IOException e) {
            redirect.addFlashAttribute("error", "채널을 읽지 못했어요: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            redirect.addFlashAttribute("error", "미리보기가 중단됐어요.");
        }
        return "redirect:/admin/churches#" + id;
    }
}
