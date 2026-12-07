package app.rema.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * AI가 만든 카드의 성경 부분을 공식 본문으로 바로잡는다.
 * <ul>
 *   <li>장절 표기를 표준형으로 고치고, 없는 장절은 검토할 부분에 올린다</li>
 *   <li>인용 본문(scriptureQuote)은 첫 장절의 공식 본문으로 바꾼다</li>
 *   <li>짧은 말씀(keyVerse)은 공식 본문에 그대로 있는 구절이면 두고, 아니면 공식 본문으로 바꾼다</li>
 * </ul>
 * 본문을 가져오지 못하면 카드를 그대로 두고 검토할 부분에 알린다.
 */
public final class ScriptureVerifier {

    private final BibleText bible;

    public ScriptureVerifier(BibleText bible) {
        this.bible = bible;
    }

    public WordCard verify(WordCard card) {
        List<String> notes = new ArrayList<>(card.uncertainPoints());
        List<String> references = new ArrayList<>();
        String firstText = null;
        boolean firstIsChapter = false;
        String firstLabel = null;

        for (String raw : card.scriptureReferences()) {
            Optional<BibleReference> parsed = BibleReference.parse(raw);
            if (parsed.isEmpty()) {
                references.add(raw);
                notes.add("구절 표기를 해석하지 못했습니다: " + raw);
                continue;
            }
            BibleReference ref = parsed.get();
            try {
                String text = bible.text(ref);
                if (text.isEmpty()) {
                    notes.add("%s 성경에 없는 구절입니다: %s".formatted(bible.version().label(), raw));
                    continue; // 없는 구절은 카드에서 뺀다
                }
                references.add(ref.label());
                if (firstText == null) {
                    firstText = text;
                    firstIsChapter = ref.wholeChapter();
                    firstLabel = ref.label();
                }
            } catch (Exception e) {
                references.add(raw);
                notes.add("공식 본문을 확인하지 못했습니다(%s): %s".formatted(raw, e.getMessage()));
            }
        }

        String quote = card.scriptureQuote();
        String keyVerse = card.keyVerse();
        if (firstText != null && firstIsChapter) {
            // 장만 적힌 구절: 장 전체를 인용하거나 1절로 채우지 않고, AI가 고른 말씀이 그 장에 있을 때만 공식 표기로 바꾼다
            String closest = card.keyVerse() == null || card.keyVerse().isBlank() ? null
                    : closestPassage(firstText, card.keyVerse());
            if (closest != null) {
                keyVerse = closest;
            } else {
                notes.add("본문이 장까지만 적혀 있어 짧은 말씀을 공식 본문으로 확인하지 못했습니다: " + firstLabel);
            }
        } else if (firstText != null) {
            quote = firstText;
            keyVerse = keyVerseFrom(card.keyVerse(), firstText);
        }
        return new WordCard(card.sermonTitle(), references, quote, keyVerse, card.keySentence(), card.summary(),
                card.application(), card.dailyMeditations(), notes);
    }

    /**
     * AI가 고른 구절을 공식 본문에서 찾아 공식 표기로 바꾼다. 받아쓰기 오류로 몇 글자 다르면
     * 공식 본문에서 가장 비슷한 자리(글자 70% 이상 일치)를 쓰고, 그것도 없으면 공식 본문 앞부분을 쓴다.
     */
    static String keyVerseFrom(String aiVerse, String official) {
        if (aiVerse != null && !aiVerse.isBlank()) {
            String closest = closestPassage(official, aiVerse);
            if (closest != null) {
                return closest;
            }
        }
        if (official.length() <= WordCard.KEY_VERSE_MAX) {
            return official;
        }
        int cut = official.lastIndexOf(' ', WordCard.KEY_VERSE_MAX - 1);
        return official.substring(0, cut > 0 ? cut : WordCard.KEY_VERSE_MAX - 1) + "…";
    }

    private static boolean ignorable(char c) {
        return Character.isWhitespace(c) || ".,!?'\"“”‘’·".indexOf(c) >= 0;
    }

    /** 띄어쓰기·문장부호를 빼고 글자 단위로 맞춰 본 뒤, 가장 많이 일치하는 공식 본문 구간 */
    private static String closestPassage(String official, String guess) {
        StringBuilder letters = new StringBuilder();
        List<Integer> positions = new ArrayList<>();
        for (int i = 0; i < official.length(); i++) {
            if (!ignorable(official.charAt(i))) {
                letters.append(official.charAt(i));
                positions.add(i);
            }
        }
        StringBuilder target = new StringBuilder();
        for (char c : guess.toCharArray()) {
            if (!ignorable(c)) {
                target.append(c);
            }
        }
        int n = target.length();
        if (n == 0 || n > letters.length()) {
            return null;
        }
        int bestStart = -1;
        int bestScore = -1;
        for (int start = 0; start + n <= letters.length(); start++) {
            int score = 0;
            for (int i = 0; i < n; i++) {
                if (letters.charAt(start + i) == target.charAt(i)) {
                    score++;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                bestStart = start;
            }
        }
        if (bestScore * 10 < n * 7) {
            return null;
        }
        return official.substring(positions.get(bestStart), positions.get(bestStart + n - 1) + 1).strip();
    }
}
