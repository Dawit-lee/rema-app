package app.rema.web;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 운영자 휴대폰 알림(텔레그램 봇). 토큰·채팅 ID가 없으면 로그에만 남긴다.
 * 알림이 실패해도 설교 처리에는 영향을 주지 않는다.
 */
@Component
public class Alerts {

    private static final Logger log = LoggerFactory.getLogger(Alerts.class);

    private final String token;
    private final String chatId;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public Alerts(@Value("${rema.telegram-token:}") String token, @Value("${rema.telegram-chat:}") String chatId) {
        this.token = token;
        this.chatId = chatId;
    }

    public void send(String text) {
        log.warn("알림: {}", text);
        if (token.isBlank() || chatId.isBlank()) {
            return;
        }
        String body = "chat_id=" + URLEncoder.encode(chatId, StandardCharsets.UTF_8)
                + "&text=" + URLEncoder.encode("[레마] " + text, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.telegram.org/bot" + token + "/sendMessage"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
            if (error != null || response.statusCode() != 200) {
                // 주소에 토큰이 있으니 오류 문구만 남긴다
                log.warn("텔레그램 알림 실패: {}", error != null ? error.getClass().getSimpleName() : "HTTP " + response.statusCode());
            }
        });
    }
}
