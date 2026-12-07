package app.rema.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 공개 유튜브 영상을 Gemini가 직접 읽어 받아쓴다. 구글이 영상을 읽으므로 AWS가 내려받지 않는다
 * (유튜브가 AWS IP의 내려받기를 막음). 2026-12-07 12/6 설교 2편으로 시험: 78분 예배 약 3분, 약 150~300원.
 * 화면은 20초에 한 장만 저해상도로 읽고(받아쓰기엔 소리면 충분), 모델의 생각은 낮춰 비용을 줄인다.
 * 키가 없거나 실패하면 호출한 쪽이 예전 경로(내려받기 → 집 Mac)로 넘어간다.
 */
@Component
public class GeminiTranscriber {

    static final String PROMPT = "이 영상은 한국 교회의 주일 예배 영상입니다. 설교자가 말한 내용을 빠짐없이 한국어로 그대로 받아쓰세요. "
            + "요약하거나 고쳐 쓰지 마세요. 성경 책 이름과 장절, 사람·지명은 정확히 적으세요. "
            + "찬양·기도·광고 등 설교가 아닌 부분은 [찬양]처럼 한 줄로만 표시하세요. 받아쓴 글만 출력하세요.";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String apiKey;
    private final String model;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

    public GeminiTranscriber(@Value("${rema.gemini-api-key:}") String apiKey,
                             @Value("${rema.gemini-model:gemini-3.8-flash}") String model) {
        this.apiKey = apiKey;
        this.model = model;
    }

    public boolean enabled() {
        return !apiKey.isBlank();
    }

    public String transcribe(String youtubeUrl) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                        "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent"))
                .timeout(Duration.ofMinutes(15))
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody(youtubeUrl))).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        return parse(response.statusCode(), response.body());
    }

    static String requestBody(String youtubeUrl) {
        ObjectNode body = JSON.createObjectNode();
        ArrayNode parts = body.putArray("contents").addObject().putArray("parts");
        ObjectNode video = parts.addObject();
        video.putObject("file_data").put("file_uri", youtubeUrl);
        video.putObject("video_metadata").put("fps", 0.05);
        parts.addObject().put("text", PROMPT);
        ObjectNode config = body.putObject("generationConfig");
        config.put("mediaResolution", "MEDIA_RESOLUTION_LOW").put("maxOutputTokens", 65536).put("temperature", 0);
        config.putObject("thinkingConfig").put("thinkingLevel", "low");
        return body.toString();
    }

    /** 응답에서 받아쓴 글만 꺼낸다. 오류·잘림·빈 글이면 IOException (일부만 받아쓴 글로 카드를 만들지 않게) */
    static String parse(int status, String body) throws IOException {
        JsonNode root = JSON.readTree(body);
        if (status != 200) {
            throw new IOException("Gemini 받아쓰기 실패 (HTTP %d): %s".formatted(status, root.path("error").path("message").asText(body)));
        }
        JsonNode candidate = root.path("candidates").path(0);
        String finish = candidate.path("finishReason").asText("");
        StringBuilder text = new StringBuilder();
        candidate.path("content").path("parts").forEach(p -> text.append(p.path("text").asText("")));
        if (!"STOP".equals(finish) || text.toString().isBlank()) {
            throw new IOException("Gemini 받아쓰기가 끝나지 않았습니다 (" + (finish.isEmpty() ? "응답 없음" : finish) + ")");
        }
        return text.toString().strip();
    }
}
