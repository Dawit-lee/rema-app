package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import app.rema.core.BibleText;
import app.rema.core.WordCard;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/** 홈 화면을 실제 템플릿으로 그려 말씀 카드 구성을 확인한다 */
class HomePageTest {

    static WordCard card(String title, String keyVerse) {
        List<WordCard.DailyMeditation> days = WordCard.WEEKDAYS.stream()
                .map(d -> new WordCard.DailyMeditation(d, "나는 " + d + "요일에 선한 양심으로 살아갑니다.", d + "요일 실천"))
                .toList();
        return new WordCard(title, List.of("베드로전서 3:16-22"), "", keyVerse, "하나님 앞에서 선한 양심을 가집시다",
                List.of("요약 하나", "요약 둘", "요약 셋"), "이번 주 적용", days, List.of());
    }

    static String render(WordCard card) throws Exception {
        return render(card, "/", null);
    }

    static String render(WordCard card, String path, Church church) throws Exception {
        Sermon sermon = new Sermon("s1", "2026-11-29T15:00:03+09:00", "유튜브 · 설교", Sermon.Status.DONE,
                null, card, "test", null, null);
        SermonStore store = mock(SermonStore.class);
        when(store.current(null)).thenReturn(Optional.of(sermon));
        when(store.of(null)).thenReturn(List.of(sermon));
        ChurchService churches = mock(ChurchService.class);
        when(churches.find(ChurchService.DEFAULT_ID)).thenReturn(Optional.empty());
        if (church != null) {
            when(churches.find(church.id)).thenReturn(Optional.of(church));
        }
        BibleText bible = mock(BibleText.class);
        when(bible.version()).thenReturn(BibleText.Version.values()[0]);

        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        ThymeleafViewResolver views = new ThymeleafViewResolver();
        views.setTemplateEngine(engine);
        views.setCharacterEncoding("UTF-8");

        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new SermonController(store, mock(SermonService.class), bible, churches, "")).setViewResolvers(views).build();
        String html = mvc.perform(get(path)).andReturn().getResponse().getContentAsString();
        // 눈으로 확인할 수 있게 build/preview/에 남긴다 (CSS는 static/rema.css를 상대 경로로)
        java.nio.file.Path out = java.nio.file.Path.of("build/preview/" + (church == null ? "home-" + Math.abs(card.sermonTitle().hashCode()) : "church-" + church.id) + ".html");
        java.nio.file.Files.createDirectories(out.getParent());
        java.nio.file.Files.writeString(out, html.replace("href=\"/rema.css\"", "href=\"../../src/main/resources/static/rema.css\"")
                .replace("src=\"/illustration.svg\"", "src=\"../../src/main/resources/static/illustration.svg\"")
                .replace("src=\"/themes/", "src=\"../../src/main/resources/static/themes/"));
        return html;
    }

    @Test
    void wordCardShowsReferenceAndVerseOnOneLineWithoutRepeatingTheSameTitle() throws Exception {
        String html = render(card("선한 양심을 가지라", "선한 양심을 가지라"));
        assertTrue(html.contains("이번 주 말씀"));
        assertTrue(html.contains("베드로전서 3:16-22 · 선한 양심을 가지라"));
        assertFalse(html.contains("설교 · 선한 양심을 가지라"), "설교 제목이 말씀과 같으면 다시 적지 않는다");
        assertFalse(html.contains(">완료<"), "지난 말씀 목록에 「완료」를 적지 않는다");
    }

    @Test
    void todayConfessionAndDayChipsComeBeforeTheWeeklyWord() throws Exception {
        String html = render(card("선한 양심을 가지라", "선한 양심을 가지라"));
        int chips = html.indexOf("data-day-chip=\"0\"");
        int today = html.indexOf("class=\"today\"");
        int word = html.indexOf("class=\"word\"");
        assertTrue(chips > 0 && chips < today && today < word, "요일 칩 → 오늘 고백 → 이번 주 말씀 순서");
        assertTrue(html.contains("aria-label=\"토요일 묵상\""));
    }

    @Test
    void adventWeekCardGetsTheAdventTheme() throws Exception {
        String html = render(card("선한 양심을 가지라", "선한 양심을 가지라")); // 2026-11-29 대림 첫 주일
        assertTrue(html.contains("<body class=\"theme-advent\">"));
        assertTrue(html.contains("src=\"/themes/advent.svg\""));
        assertTrue(html.contains("class=\"theme-chip\">대림<"));
    }

    @Test
    void waitingChurchShowsProgressSteps() throws Exception {
        Church waiting = AmenApiTest.church("UCwait", Church.Status.REQUESTED, false);
        waiting.name = "예시교회";
        String html = render(card("선한 양심을 가지라", "선한 양심을 가지라"), "/c/UCwait", waiting);
        assertTrue(html.contains("레마를 준비하고 있어요"));
        assertTrue(html.contains("교회 공식 채널 확인"));
    }

    @Test
    void differentSermonTitleIsStillShown() throws Exception {
        String html = render(card("왜 한길인가?", "선한 양심을 가지라"));
        assertTrue(html.contains("설교 · 왜 한길인가?"));
    }
}
