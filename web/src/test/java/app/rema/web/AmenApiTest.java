package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AmenApiTest {

    @TempDir
    Path data;

    /** 2026-11-16 23:30 UTC = 한국 시간 11월 17일 08:30 */
    final Clock clock = Clock.fixed(Instant.parse("2026-11-16T23:30:00Z"), SermonService.SEOUL);

    static Church church(String id, Church.Status status, boolean primary) {
        Church c = new Church();
        c.id = id;
        c.status = status;
        c.primary = primary;
        return c;
    }

    @Test
    void countsPerChurchAndKoreanDayNeverBelowZeroAndSurvivesRestart() throws Exception {
        AmenCounter counter = new AmenCounter(data.toString(), clock);
        assertEquals(new AmenCounter.Count("2026-11-17", 0), counter.today("A"));
        counter.add("A", 1);
        counter.add("A", 1);
        counter.add("B", -1);
        assertEquals(1, counter.add("A", -1).count());
        assertEquals(0, counter.today("B").count());

        AmenCounter reloaded = new AmenCounter(data.toString(), clock);
        assertEquals(1, reloaded.today("A").count());
        AmenCounter nextDay = new AmenCounter(data.toString(), Clock.offset(clock, java.time.Duration.ofDays(1)));
        assertEquals(new AmenCounter.Count("2026-11-18", 0), nextDay.today("A"));
    }

    @Test
    void apiCountsUnderChannelIdAndOnlyForChurchesShowingCards() throws Exception {
        ChurchService churches = mock(ChurchService.class);
        Church example = church("UCexample", Church.Status.APPROVED, true);
        when(churches.find("default")).thenReturn(Optional.of(example));
        when(churches.find("UCexample")).thenReturn(Optional.of(example));
        when(churches.find("UCwaiting")).thenReturn(Optional.of(church("UCwaiting", Church.Status.REQUESTED, false)));
        when(churches.find("nope")).thenReturn(Optional.empty());
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AppApiController(
                mock(SermonStore.class), churches, new AmenCounter(data.toString(), clock), data.toString())).build();

        mvc.perform(get("/api/churches/default/amens")).andExpect(status().isOk())
                .andExpect(content().json("{\"date\":\"2026-11-17\",\"count\":0}"));
        mvc.perform(post("/api/churches/default/amens")).andExpect(content().json("{\"count\":1}"));
        mvc.perform(post("/api/churches/UCexample/amens")).andExpect(content().json("{\"count\":2}"));
        mvc.perform(delete("/api/churches/default/amens")).andExpect(content().json("{\"count\":1}"));
        mvc.perform(get("/api/churches/UCexample/amens")).andExpect(content().json("{\"count\":1}"));

        mvc.perform(post("/api/churches/UCwaiting/amens")).andExpect(status().isNotFound());
        mvc.perform(get("/api/churches/nope/amens")).andExpect(status().isNotFound());
    }

    @Test
    void amenApiIsNotBehindAdminPassword() {
        assertEquals(false, AdminAuthFilter.isAdminRequest("POST", "/api/churches/default/amens"));
        assertEquals(false, AdminAuthFilter.isAdminRequest("DELETE", "/api/churches/default/amens"));
    }
}
