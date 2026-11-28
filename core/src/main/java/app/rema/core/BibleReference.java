package app.rema.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "요한복음 14:6", "마태복음 1:22-23", "로마서 8장 28절", "시편 23편" 같은 장절 표기.
 * book은 1(창세기)~66(요한계시록), verseFrom/verseTo가 0이면 장 전체.
 */
public record BibleReference(int book, String bookName, int chapter, int verseFrom, int verseTo) {

    /** 개역개정 책 이름. 순서가 곧 책 번호(1~66)다. */
    static final List<String> BOOKS = List.of(
            "창세기", "출애굽기", "레위기", "민수기", "신명기", "여호수아", "사사기", "룻기", "사무엘상", "사무엘하",
            "열왕기상", "열왕기하", "역대상", "역대하", "에스라", "느헤미야", "에스더", "욥기", "시편", "잠언",
            "전도서", "아가", "이사야", "예레미야", "예레미야애가", "에스겔", "다니엘", "호세아", "요엘", "아모스",
            "오바댜", "요나", "미가", "나훔", "하박국", "스바냐", "학개", "스가랴", "말라기",
            "마태복음", "마가복음", "누가복음", "요한복음", "사도행전", "로마서", "고린도전서", "고린도후서",
            "갈라디아서", "에베소서", "빌립보서", "골로새서", "데살로니가전서", "데살로니가후서", "디모데전서",
            "디모데후서", "디도서", "빌레몬서", "히브리서", "야고보서", "베드로전서", "베드로후서", "요한일서",
            "요한이서", "요한삼서", "유다서", "요한계시록");

    /** 줄임말과 다른 표기. 위 BOOKS와 같은 순서 */
    private static final List<String> SHORT = List.of(
            "창", "출", "레", "민", "신", "수", "삿", "룻", "삼상", "삼하", "왕상", "왕하", "대상", "대하", "스", "느",
            "에", "욥", "시", "잠", "전", "아", "사", "렘", "애", "겔", "단", "호", "욜", "암", "옵", "욘", "미", "나",
            "합", "습", "학", "슥", "말", "마", "막", "눅", "요", "행", "롬", "고전", "고후", "갈", "엡", "빌", "골",
            "살전", "살후", "딤전", "딤후", "딛", "몬", "히", "약", "벧전", "벧후", "요일", "요이", "요삼", "유", "계");

    private static final List<String[]> ALIASES = List.of(
            new String[] {"요한1서", "요한일서"}, new String[] {"요한2서", "요한이서"}, new String[] {"요한3서", "요한삼서"},
            new String[] {"요한 계시록", "요한계시록"}, new String[] {"계시록", "요한계시록"}, new String[] {"시편서", "시편"},
            new String[] {"애가", "예레미야애가"}, new String[] {"유다", "유다서"}, new String[] {"빌레몬", "빌레몬서"});

    private static final Pattern NUMBERS = Pattern.compile(
            "^\\s*(\\d+)\\s*(?:[:：장편]\\s*(\\d+)\\s*절?(?:\\s*[-~–]\\s*(\\d+)\\s*절?)?)?\\s*(?:장|편)?\\s*$");

    public static Optional<BibleReference> parse(String text) {
        String s = text.strip();
        for (String[] alias : ALIASES) {
            if (s.startsWith(alias[0])) {
                s = alias[1] + s.substring(alias[0].length());
            }
        }
        // 긴 이름부터 맞춰 본다 (요한복음 vs 요한일서, 요 vs 요일)
        List<String[]> names = new ArrayList<>();
        for (int i = 0; i < BOOKS.size(); i++) {
            names.add(new String[] {BOOKS.get(i), String.valueOf(i + 1)});
            names.add(new String[] {SHORT.get(i), String.valueOf(i + 1)});
        }
        names.sort((a, b) -> b[0].length() - a[0].length());
        for (String[] name : names) {
            if (!s.startsWith(name[0])) {
                continue;
            }
            Matcher m = NUMBERS.matcher(s.substring(name[0].length()));
            if (!m.matches()) {
                continue;
            }
            int book = Integer.parseInt(name[1]);
            int chapter = Integer.parseInt(m.group(1));
            int from = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            int to = m.group(3) == null ? from : Integer.parseInt(m.group(3));
            if (chapter < 1 || to < from) {
                return Optional.empty();
            }
            return Optional.of(new BibleReference(book, BOOKS.get(book - 1), chapter, from, to));
        }
        return Optional.empty();
    }

    public boolean wholeChapter() {
        return verseFrom == 0;
    }

    /** 표준 표기: "요한복음 14:6", "마태복음 1:22-23", "시편 23편" */
    public String label() {
        String unit = book == 19 ? "편" : "장";
        if (wholeChapter()) {
            return bookName + " " + chapter + unit;
        }
        return bookName + " " + chapter + ":" + verseFrom + (verseTo > verseFrom ? "-" + verseTo : "");
    }
}
