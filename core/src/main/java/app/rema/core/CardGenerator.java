package app.rema.core;

import app.rema.core.CardPrompt.SourceKind;
import com.openai.client.OpenAIClient;
import com.openai.models.Reasoning;
import com.openai.models.ReasoningEffort;
import com.openai.models.responses.ResponseStatus;
import com.openai.models.responses.StructuredResponse;
import com.openai.models.responses.StructuredResponseCreateParams;

/** 설교 원문(메모·받아쓰기)으로 OpenAI GPT를 호출해 말씀 카드를 만든다. */
public final class CardGenerator {

    public static final String DEFAULT_MODEL = "gpt-5.5";

    public record Result(WordCard card, String model, long inputTokens, long outputTokens, double seconds) {}

    private final OpenAIClient openai;
    private final String model;
    private final ReasoningEffort effort;
    private final ScriptureVerifier verifier;

    /** verifier가 있으면 카드의 성경 구절·본문을 공식 본문으로 바로잡는다 (null이면 그대로) */
    public CardGenerator(OpenAIClient openai, String model, ReasoningEffort effort, ScriptureVerifier verifier) {
        this.openai = openai;
        this.model = model;
        this.effort = effort;
        this.verifier = verifier;
    }

    public static StructuredResponseCreateParams<WordCard> params(
            String sourceText, SourceKind kind, String model, ReasoningEffort effort) {
        return params(sourceText, kind, null, model, effort);
    }

    public static StructuredResponseCreateParams<WordCard> params(
            String sourceText, SourceKind kind, String videoTitle, String model, ReasoningEffort effort) {
        return StructuredResponseCreateParams.<WordCard>builder()
                .model(model)
                .maxOutputTokens(16000L)
                .instructions(CardPrompt.SYSTEM)
                .input(CardPrompt.userMessage(sourceText, kind, videoTitle))
                .reasoning(Reasoning.builder().effort(effort).build())
                .text(WordCard.class)
                .build();
    }

    public Result generate(String sourceText, SourceKind kind) {
        return generate(sourceText, kind, null);
    }

    /** videoTitle: 유튜브 영상 제목(설교 제목·본문을 그대로 쓰게). 없으면 null */
    public Result generate(String sourceText, SourceKind kind, String videoTitle) {
        long started = System.currentTimeMillis();
        StructuredResponse<WordCard> response = openai.responses().create(params(sourceText, kind, videoTitle, model, effort));
        double seconds = (System.currentTimeMillis() - started) / 1000.0;

        if (response.status().map(s -> !s.equals(ResponseStatus.COMPLETED)).orElse(false)) {
            String reason = response.incompleteDetails().flatMap(d -> d.reason()).map(Object::toString).orElse("알 수 없음");
            throw new IllegalStateException("카드 생성이 끝나지 않았습니다 (사유: %s)".formatted(reason));
        }
        WordCard card = response.output().stream()
                .flatMap(item -> item.message().stream())
                .flatMap(message -> message.content().stream())
                .flatMap(content -> content.outputText().stream())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("카드 JSON을 받지 못했습니다 (모델이 거절했을 수 있음)"));

        long inputTokens = response.usage().map(u -> u.inputTokens()).orElse(0L);
        long outputTokens = response.usage().map(u -> u.outputTokens()).orElse(0L);
        if (verifier != null) {
            card = verifier.verify(card);
        }
        String servedBy = response.model().chat().map(Object::toString)
                .or(() -> response.model().string())
                .orElse(model);
        return new Result(card, servedBy, inputTokens, outputTokens, seconds);
    }
}
