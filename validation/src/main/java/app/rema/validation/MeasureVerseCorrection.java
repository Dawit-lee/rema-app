package app.rema.validation;

import app.rema.core.BibleReference;
import app.rema.core.BibleText;
import app.rema.core.CardGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.models.Reasoning;
import com.openai.models.ReasoningEffort;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * "성경 본문을 공식 본문으로 바로잡는" 기능의 필요와 동작을 수치로 잰다. 운영 데이터는 읽기만 한다.
 *
 * <pre>
 *   ./gradlew -q :validation:measure --args="--cards measure/cards-public.json --out measure/results"
 *   ./gradlew -q :validation:measure --args="--cards ../web/data/sermons --work ../web/data/work --llm --out measure/results"
 * </pre>
 *
 * <ul>
 *   <li>pipeline: 만들어진 카드의 장절이 해석·조회되는지, 카드 본문이 공식 본문과 같은지</li>
 *   <li>llm(--llm, OPENAI_API_KEY 필요): 같은 모델에게 구절 본문을 기억으로 쓰게 해 공식 본문과 비교</li>
 *   <li>transcript(--work): 받아쓰기 원문에 나온 인용이 공식 본문과 같은지</li>
 * </ul>
 */
public final class MeasureVerseCorrection {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final String EFFORT = "medium"; // web/application.properties의 rema.effort와 같게

    /** 받아쓰기에서 이만큼(글자 비율) 겹치는 구간이 있어야 "설교자가 그 구절을 읽었다"고 본다 */
    private static final double QUOTED = 0.75;

    private static Path cacheDir;

    public static void main(String[] args) throws Exception {
        selfCheck();
        Path cards = null;
        Path work = null;
        Path out = Path.of("measure/results");
        boolean llm = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--cards" -> cards = Path.of(args[++i]);
                case "--work" -> work = Path.of(args[++i]);
                case "--out" -> out = Path.of(args[++i]);
                case "--llm" -> llm = true;
                default -> throw new IllegalArgumentException("모르는 옵션: " + args[i]);
            }
        }
        if (cards == null) {
            throw new IllegalArgumentException("--cards <카드 JSON 파일 또는 sermons 폴더> 가 필요합니다");
        }
        if (llm && System.getenv("OPENAI_API_KEY") == null) {
            System.err.println("OPENAI_API_KEY가 없어 --llm 측정은 건너뜁니다.");
            llm = false;
        }
        Files.createDirectories(out);
        cacheDir = Path.of("output/bible"); // GenerateCard와 같은 캐시 (git 제외)
        BibleText rhv = new BibleText(BibleText.Version.RHV, cacheDir);
        BibleText gae = new BibleText(BibleText.Version.GAE, cacheDir);
        String model = System.getenv().getOrDefault("REMA_MODEL", CardGenerator.DEFAULT_MODEL);
        OpenAIClient openai = llm ? OpenAIOkHttpClient.fromEnv() : null;

        // 앞선 실행의 LLM 답을 다시 쓴다 (같은 구절을 두 번 묻지 않음)
        Path llmFile = out.resolve("llm-answers.json");
        ObjectNode llmAnswers = Files.exists(llmFile) ? (ObjectNode) JSON.readTree(llmFile.toFile()) : JSON.createObjectNode();

        ArrayNode sermons = JSON.createArrayNode();
        for (JsonNode sermon : loadSermons(cards)) {
            JsonNode card = sermon.get("card");
            String id = sermon.get("id").asText();
            ObjectNode row = sermons.addObject();
            row.put("id", id);
            row.put("source", sermon.path("source").asText());
            row.put("cardModel", sermon.path("model").asText(""));

            // ── 2. 현재 방식의 결과 ──
            ArrayNode refs = row.putArray("references");
            List<BibleReference> verses = new ArrayList<>(); // 절 하나씩으로 펼친 것 (장 전체 표기는 제외)
            BibleReference first = null;
            for (JsonNode raw : card.get("scriptureReferences")) {
                ObjectNode r = refs.addObject();
                r.put("raw", raw.asText());
                Optional<BibleReference> parsed = BibleReference.parse(raw.asText());
                r.put("parsed", parsed.isPresent());
                if (parsed.isEmpty()) {
                    continue;
                }
                BibleReference ref = parsed.get();
                String text = fetch(rhv, ref);
                r.put("found", !text.isEmpty());
                r.put("standardLabel", ref.label().equals(raw.asText()));
                if (text.isEmpty()) {
                    continue;
                }
                if (first == null) {
                    first = ref;
                }
                if (!ref.wholeChapter()) {
                    for (int v = ref.verseFrom(); v <= ref.verseTo(); v++) {
                        verses.add(new BibleReference(ref.book(), ref.bookName(), ref.chapter(), v, v));
                    }
                }
            }
            String official = first == null ? "" : fetch(rhv, first);
            row.put("quoteVerses", first == null ? 0 : first.verseTo() - first.verseFrom() + 1);
            // 카드를 만든 뒤 번역본 설정이 바뀌었을 수 있어, 어느 번역본의 공식 본문과 같은지 본다
            String officialGae = first == null ? "" : fetch(gae, first);
            String quote = card.path("scriptureQuote").asText();
            String keyVerse = card.path("keyVerse").asText();
            row.put("quoteEquals", first == null ? "NONE" : quote.equals(official) ? "RHV" : quote.equals(officialGae) ? "GAE" : "NONE");
            row.put("keyVerseIn", first == null ? "NONE" : official.contains(keyVerse) ? "RHV" : officialGae.contains(keyVerse) ? "GAE" : "NONE");
            if (card.has("uncertainPoints")) { // 공개 화면에는 검토할 부분이 없어, 없으면 못 잰 것으로 남긴다
                int review = 0;
                for (JsonNode note : card.get("uncertainPoints")) {
                    String n = note.asText();
                    if (n.startsWith("구절 표기를 해석하지 못했습니다") || n.contains("성경에 없는 구절입니다")
                            || n.startsWith("공식 본문을 확인하지 못했습니다")) {
                        review++;
                    }
                }
                row.put("reviewNotesFromVerifier", review);
                row.put("uncertainPointsTotal", card.get("uncertainPoints").size());
            }

            // ── 1. LLM이 기억으로 쓴 본문 / 3. 받아쓰기 인용 ──
            Path transcriptFile = work == null ? null : work.resolve(id).resolve("transcript.txt");
            String transcript = transcriptFile != null && Files.exists(transcriptFile)
                    ? letters(Files.readString(transcriptFile)) : null;
            row.put("transcriptAvailable", transcript != null);
            ArrayNode verseRows = row.putArray("verses");
            for (BibleReference verse : verses) {
                ObjectNode v = verseRows.addObject();
                String label = verse.label();
                String officialVerse = fetch(rhv, verse);
                v.put("label", label);
                v.put("official", officialVerse);

                if (openai != null && !llmAnswers.has(label)) {
                    ask(openai, model, label, llmAnswers);
                    JSON.writeValue(llmFile.toFile(), llmAnswers);
                }
                if (llmAnswers.has(label)) {
                    String answer = llmAnswers.get(label).get("answer").asText();
                    String kind = compare(officialVerse, answer);
                    v.put("llmAnswer", answer);
                    v.put("llm", kind);
                    if (kind.equals("WORD_DIFF") && letters(answer).equals(letters(fetch(gae, verse)))) {
                        v.put("llmWroteOtherVersion", true); // 개역한글을 물었는데 개역개정을 씀
                    }
                }
                if (transcript != null) {
                    // 설교자가 어느 번역본을 읽었는지 모르므로 두 번역본 가운데 더 가까운 쪽과 비교한다
                    Match a = bestMatch(transcript, letters(officialVerse));
                    Match b = bestMatch(transcript, letters(fetch(gae, verse)));
                    Match best = b.score > a.score ? b : a;
                    v.put("transcriptCloserTo", best == a ? "RHV" : "GAE");
                    v.put("transcriptSimilarity", Math.round(best.score * 1000) / 1000.0);
                    v.put("transcript", best.score == 1.0 ? "EXACT" : best.score >= QUOTED ? "DIFFERENT" : "NOT_QUOTED");
                    if (best.score >= QUOTED && best.score < 1.0) {
                        v.put("transcriptPassage", best.passage); // 띄어쓰기·문장부호 뺀 글자
                    }
                }
            }
        }

        ObjectNode result = JSON.createObjectNode();
        result.put("measuredAt", java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Seoul")).toString());
        result.put("bibleVersion", "RHV(개역한글), 출처 m.holybible.or.kr");
        result.put("llmModel", model);
        result.put("llmEffort", EFFORT);
        result.set("sermons", sermons);
        JSON.writeValue(out.resolve("result.json").toFile(), result);
        String summary = summarize(result, llmAnswers);
        Files.writeString(out.resolve("summary.txt"), summary);
        System.out.print(summary);
    }

    private static List<JsonNode> loadSermons(Path cards) throws IOException {
        List<JsonNode> all = new ArrayList<>();
        if (Files.isDirectory(cards)) {
            try (Stream<Path> files = Files.list(cards)) {
                for (Path p : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                    all.add(JSON.readTree(p.toFile()));
                }
            }
        } else {
            JSON.readTree(cards.toFile()).forEach(all::add);
        }
        all.removeIf(s -> !"DONE".equals(s.path("status").asText()) || !s.hasNonNull("card"));
        all.sort((a, b) -> a.path("createdAt").asText().compareTo(b.path("createdAt").asText()));
        return all;
    }

    /** 앱과 같은 BibleText로 가져온다. 캐시에 없는 장을 받을 때만 1초 쉬어 요청이 몰리지 않게 한다 */
    private static String fetch(BibleText bible, BibleReference ref) throws IOException, InterruptedException {
        Path cached = cacheDir.resolve(bible.version().name()).resolve(ref.book() + "-" + ref.chapter() + ".txt");
        if (!Files.exists(cached)) {
            Thread.sleep(1000);
        }
        return bible.text(ref);
    }

    private static void ask(OpenAIClient openai, String model, String label, ObjectNode answers) {
        ResponseCreateParams params = ResponseCreateParams.builder()
                .model(model)
                .maxOutputTokens(4000L)
                .instructions("개역한글 성경 본문을 한 글자도 바꾸지 않고 그대로 씁니다. "
                        + "장절 번호, 따옴표, 설명 없이 본문만 한 줄로 출력하세요.")
                .input(label + "의 개역한글 본문을 써 주세요.")
                .reasoning(Reasoning.builder().effort(ReasoningEffort.of(EFFORT)).build())
                .build();
        Response response = openai.responses().create(params);
        String text = response.output().stream()
                .flatMap(item -> item.message().stream())
                .flatMap(message -> message.content().stream())
                .flatMap(content -> content.outputText().stream())
                .map(t -> t.text())
                .findFirst().orElse("");
        ObjectNode a = answers.putObject(label);
        a.put("answer", text.strip());
        a.put("inputTokens", response.usage().map(u -> u.inputTokens()).orElse(0L));
        a.put("outputTokens", response.usage().map(u -> u.outputTokens()).orElse(0L));
        System.err.println("  LLM " + label);
    }

    /** EXACT: 글자까지 같음, FORMAT_ONLY: 띄어쓰기·문장부호만 다름, WORD_DIFF: 글자가 다름 */
    static String compare(String official, String answer) {
        if (official.equals(answer.strip())) {
            return "EXACT";
        }
        return letters(official).equals(letters(answer)) ? "FORMAT_ONLY" : "WORD_DIFF";
    }

    /** 띄어쓰기·문장부호를 뺀 글자만 */
    static String letters(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().filter(Character::isLetterOrDigit).forEach(b::appendCodePoint);
        return b.toString();
    }

    record Match(double score, String passage) {}

    /** text에서 verse와 가장 많이 겹치는(최장 공통 부분열 / verse 길이) 같은 길이 구간 */
    static Match bestMatch(String text, String verse) {
        int n = verse.length();
        if (n == 0 || text.length() < n) {
            return new Match(0, "");
        }
        if (text.contains(verse)) {
            return new Match(1.0, verse);
        }
        // 받아쓰기는 글자가 빠지거나 더해지므로 구간을 20% 넉넉히 잡는다
        int window = Math.min(text.length(), n + n / 5);
        int best = -1;
        int bestStart = 0;
        for (int start = 0; start + window <= text.length(); start += 2) {
            int score = lcs(text, start, window, verse);
            if (score > best) {
                best = score;
                bestStart = start;
            }
        }
        // 구간이 넉넉해 100%가 나와도 그대로 들어 있지는 않으므로 1.0 미만으로 둔다
        return new Match(Math.min((double) best / n, 0.999), text.substring(bestStart, bestStart + window));
    }

    private static int lcs(String text, int start, int window, String verse) {
        int[] prev = new int[verse.length() + 1];
        int[] cur = new int[verse.length() + 1];
        for (int i = 0; i < window; i++) {
            char c = text.charAt(start + i);
            for (int j = 1; j <= verse.length(); j++) {
                cur[j] = c == verse.charAt(j - 1) ? prev[j - 1] + 1 : Math.max(prev[j], cur[j - 1]);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[verse.length()];
    }

    private static String summarize(JsonNode result, JsonNode llmAnswers) {
        int sermons = 0, refs = 0, parsed = 0, found = 0, standard = 0, wholeChapter = 0;
        int quoteVerses = 0, quoteOk = 0, quoteGae = 0, keyVerseOk = 0, reviewKnown = 0, review = 0;
        int verses = 0, asked = 0, exact = 0, format = 0, word = 0, otherVersion = 0;
        int withTranscript = 0, tExact = 0, tDiff = 0, tNot = 0, closerGae = 0;
        long in = 0, outTokens = 0;
        for (JsonNode s : result.get("sermons")) {
            sermons++;
            for (JsonNode r : s.get("references")) {
                refs++;
                parsed += r.path("parsed").asBoolean() ? 1 : 0;
                found += r.path("found").asBoolean() ? 1 : 0;
                standard += r.path("standardLabel").asBoolean() ? 1 : 0;
                wholeChapter += r.get("raw").asText().matches(".*\\d+\\s*[장편]$") ? 1 : 0;
            }
            int qv = s.get("quoteVerses").asInt();
            quoteVerses += qv;
            quoteOk += s.get("quoteEquals").asText().equals("RHV") ? qv : 0;
            quoteGae += s.get("quoteEquals").asText().equals("GAE") ? qv : 0;
            keyVerseOk += s.get("keyVerseIn").asText().equals("NONE") ? 0 : 1;
            if (s.has("reviewNotesFromVerifier")) {
                reviewKnown++;
                review += s.get("reviewNotesFromVerifier").asInt();
            }
            for (JsonNode v : s.get("verses")) {
                verses++;
                if (v.has("llm")) {
                    asked++;
                    switch (v.get("llm").asText()) {
                        case "EXACT" -> exact++;
                        case "FORMAT_ONLY" -> format++;
                        default -> word++;
                    }
                    otherVersion += v.path("llmWroteOtherVersion").asBoolean() ? 1 : 0;
                    JsonNode a = llmAnswers.get(v.get("label").asText());
                    in += a.get("inputTokens").asLong();
                    outTokens += a.get("outputTokens").asLong();
                }
                if (v.has("transcript")) {
                    withTranscript++;
                    switch (v.get("transcript").asText()) {
                        case "EXACT" -> tExact++;
                        case "DIFFERENT" -> tDiff++;
                        default -> tNot++;
                    }
                    if (!v.get("transcript").asText().equals("NOT_QUOTED")) {
                        closerGae += v.get("transcriptCloserTo").asText().equals("GAE") ? 1 : 0;
                    }
                }
            }
        }
        StringBuilder b = new StringBuilder();
        b.append("측정 시각: %s%n".formatted(result.get("measuredAt").asText()));
        b.append("설교 %d편, 카드의 장절 표기 %d개(그중 장 전체 표기 %d개), 절 단위로 펼치면 %d구절%n%n"
                .formatted(sermons, refs, wholeChapter, verses));
        b.append("[2] 현재 방식(장절만 추출 → 공식 본문으로 교체)\n");
        b.append("  장절 표기 %d개 중 해석 성공 %d개, 공식 본문에 있는 것 %d개, 표준 표기와 같은 것 %d개%n"
                .formatted(refs, parsed, found, standard));
        b.append("  카드 본문(첫 장절) %d구절 중 공식 개역한글과 글자까지 같은 것 %d구절, 공식 개역개정과 글자까지 같은 것 %d구절, 어느 쪽과도 다른 것 %d구절%n"
                .formatted(quoteVerses, quoteOk, quoteGae, quoteVerses - quoteOk - quoteGae));
        b.append("  짧은 말씀(keyVerse) %d개 중 공식 본문(둘 중 하나)에 그대로 들어 있는 것 %d개%n".formatted(sermons, keyVerseOk));
        b.append(reviewKnown == 0 ? "  검토할 부분: 입력에 없어 못 잼\n"
                : "  검토할 부분을 확인한 카드 %d편에서, 해석·조회 실패로 검토할 부분에 간 장절 %d개%n".formatted(reviewKnown, review));
        b.append("%n[1] LLM(%s, effort %s)이 기억으로 쓴 개역한글 본문%n"
                .formatted(result.get("llmModel").asText(), result.get("llmEffort").asText()));
        if (asked == 0) {
            b.append("  실행하지 않음 (OPENAI_API_KEY 없음 또는 --llm 없음)\n");
        } else {
            b.append("  %d구절 중 글자까지 일치 %d, 띄어쓰기·문장부호만 다름 %d, 글자가 다름 %d (그중 개역개정 본문을 쓴 것 %d)%n"
                    .formatted(asked, exact, format, word, otherVersion));
            b.append("  호출 %d번, 입력 %d / 출력 %d 토큰%n".formatted(asked, in, outTokens));
        }
        b.append("\n[3] 받아쓰기 원문의 성경 인용\n");
        if (withTranscript == 0) {
            b.append("  실행하지 않음 (--work 없음 또는 transcript.txt 없음)\n");
        } else {
            b.append("  %d구절 중 원문에서 인용을 찾은 것 %d구절(공식 본문과 글자까지 같음 %d, 다름 %d), 인용을 찾지 못한 것 %d구절%n"
                    .formatted(withTranscript, tExact + tDiff, tExact, tDiff, tNot));
            b.append("  인용을 찾은 %d구절 중 개역개정 쪽에 더 가까운 것 %d구절%n".formatted(tExact + tDiff, closerGae));
        }
        return b.toString();
    }

    private static void selfCheck() {
        check(compare("가나 다라", "가나 다라").equals("EXACT"));
        check(compare("가나 다라", "가나, 다 라.").equals("FORMAT_ONLY"));
        check(compare("가나 다라", "가나 다마").equals("WORD_DIFF"));
        check(bestMatch("앞말가나다라마바사뒷말", "가나다라마바사").score() == 1.0);
        Match near = bestMatch("앞말앞말가나다라마바자아차카뒷말뒷말", "가나다라마바사아차카");
        check(near.score() >= 0.9 && near.score() < 1.0);
        check(bestMatch("전혀상관없는문장이여기에길게있습니다", "가나다라마바사아차카").score() < QUOTED);
    }

    private static void check(boolean ok) {
        if (!ok) {
            throw new AssertionError("자가 점검 실패");
        }
    }
}
