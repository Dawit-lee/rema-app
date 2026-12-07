package app.rema.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ThemeTest {

    static Theme on(String date) {
        return Theme.of(LocalDate.parse(date));
    }

    @Test
    void easterDates() {
        assertEquals(LocalDate.of(2026, 4, 5), Theme.easter(2026));
        assertEquals(LocalDate.of(2027, 3, 28), Theme.easter(2027));
        assertEquals(LocalDate.of(2028, 4, 16), Theme.easter(2028));
    }

    @Test
    void churchSeasonsByDate() {
        assertEquals(Theme.ADVENT, on("2026-11-29"));   // 대림 첫 주일
        assertEquals(Theme.ADVENT, on("2026-12-24"));
        assertEquals(Theme.CHRISTMAS, on("2026-12-25"));
        assertEquals(Theme.CHRISTMAS, on("2027-01-05"));
        assertEquals(Theme.LENT, on("2027-02-10"));     // 재의 수요일
        assertEquals(Theme.LENT, on("2027-03-27"));
        assertEquals(Theme.EASTER, on("2027-03-28"));
        assertEquals(Theme.EASTER, on("2027-05-15"));
        assertEquals(Theme.PENTECOST, on("2027-05-16"));
        assertEquals(Theme.PENTECOST, on("2027-05-22"));
        assertEquals(Theme.THANKS, on("2026-11-15"));   // 11월 셋째 주일
        assertEquals(Theme.THANKS, on("2026-11-21"));
        assertEquals(Theme.ADVENT, on("2027-11-28"));
    }

    @Test
    void ordinaryWeeksAlternateSproutAndLamp() {
        Theme a = on("2026-11-08"), b = on("2026-11-01");
        assertNotEquals(a, b);
        assertEquals(a, on("2026-11-14"), "같은 주는 같은 그림");
        assertEquals(false, a.season());
    }

    @Test
    void unreadableDateFallsBackToSprout() {
        assertEquals(Theme.SPROUT, Theme.of(new Sermon("x", "어제", "", Sermon.Status.DONE, null, null, null, null, null)));
        assertEquals(Theme.ADVENT, Theme.of(new Sermon("x", "2026-11-29T15:00:03.644+09:00", "", Sermon.Status.DONE, null, null, null, null, null)));
    }
}
