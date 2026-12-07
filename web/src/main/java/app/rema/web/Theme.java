package app.rema.web;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;

/**
 * 말씀 카드의 기간별 테마. 카드를 만든 날짜(주일)로 교회력 절기를 고른다.
 * 절기 주간은 색과 그림이 바뀌고, 평상 주간은 기본 색에 그림만 새싹·등불을 한 주씩 번갈아 쓴다.
 * 이름(name().toLowerCase())은 CSS 클래스 theme-{이름}과 그림 /themes/{이름}.svg에 쓴다.
 */
public enum Theme {
    SPROUT("새싹", false),
    LAMP("등불", false),
    ADVENT("대림", true),
    CHRISTMAS("성탄", true),
    LENT("사순", true),
    EASTER("부활", true),
    PENTECOST("성령강림", true),
    THANKS("추수감사", true);

    private final String label;
    private final boolean season;

    Theme(String label, boolean season) {
        this.label = label;
        this.season = season;
    }

    public String label() {
        return label;
    }

    /** 절기면 색까지 바뀐다. 평상(새싹·등불)은 그림만 */
    public boolean season() {
        return season;
    }

    public String key() {
        return name().toLowerCase();
    }

    /** 설교 카드를 만든 날짜(서울 시간)의 테마. 날짜를 못 읽으면 새싹 */
    public static Theme of(Sermon sermon) {
        try {
            return of(OffsetDateTime.parse(sermon.createdAt()).toLocalDate());
        } catch (DateTimeParseException | NullPointerException e) {
            return SPROUT;
        }
    }

    /**
     * 그날이 속한 기간. 대림(성탄 전 넷째 주일~12/24), 성탄(12/25~1/5), 사순(재의 수요일~부활 전날),
     * 부활(부활절~성령강림 전날), 성령강림(그 주일부터 한 주), 추수감사(11월 셋째 주일부터 한 주).
     */
    public static Theme of(LocalDate date) {
        int year = date.getYear();
        LocalDate christmas = LocalDate.of(year, 12, 25);
        LocalDate advent = christmas.minusDays(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)).minusWeeks(3);
        if (!date.isBefore(advent) && date.isBefore(christmas)) {
            return ADVENT;
        }
        if (!date.isBefore(christmas) || !date.isAfter(LocalDate.of(year, 1, 5))) {
            return CHRISTMAS;
        }
        LocalDate easter = easter(year);
        LocalDate pentecost = easter.plusWeeks(7);
        if (!date.isBefore(easter.minusDays(46)) && date.isBefore(easter)) {
            return LENT;
        }
        if (!date.isBefore(easter) && date.isBefore(pentecost)) {
            return EASTER;
        }
        if (!date.isBefore(pentecost) && date.isBefore(pentecost.plusWeeks(1))) {
            return PENTECOST;
        }
        LocalDate thanks = LocalDate.of(year, 11, 1).with(TemporalAdjusters.dayOfWeekInMonth(3, DayOfWeek.SUNDAY));
        if (!date.isBefore(thanks) && date.isBefore(thanks.plusWeeks(1))) {
            return THANKS;
        }
        // 평상 주간: 주일 기준 주마다 새싹·등불 번갈아
        LocalDate sunday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        return ChronoUnit.WEEKS.between(LocalDate.of(2026, 1, 4), sunday) % 2 == 0 ? SPROUT : LAMP;
    }

    /** 부활절(그레고리력, 익명 그레고리오 계산법) */
    static LocalDate easter(int year) {
        int a = year % 19, b = year / 100, c = year % 100, d = b / 4, e = b % 4;
        int f = (b + 8) / 25, g = (b - f + 1) / 3, h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4, k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7, m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31, day = (h + l - 7 * m + 114) % 31 + 1;
        return LocalDate.of(year, month, day);
    }
}
