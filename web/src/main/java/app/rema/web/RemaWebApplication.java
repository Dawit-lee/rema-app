package app.rema.web;

import app.rema.core.BibleText;
import app.rema.core.CardGenerator;
import app.rema.core.ScriptureVerifier;
import app.rema.core.Transcriber;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.models.ReasoningEffort;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class RemaWebApplication {

    public static void main(String[] args) {
        SpringApplication.run(RemaWebApplication.class, args);
    }

    // OPENAI_API_KEY 환경 변수(루트 .env → Gradle bootRun)에서 키를 읽는다.
    @Bean
    OpenAIClient openAiClient() {
        return OpenAIOkHttpClient.fromEnv();
    }

    @Bean
    Transcriber transcriber(OpenAIClient openai) {
        return new Transcriber(openai);
    }

    /** 성경 본문 (개역개정 GAE / 개역한글 RHV). 받은 장은 data/bible에 저장해 둔다. */
    @Bean
    BibleText bibleText(@Value("${rema.bible-version}") String version, @Value("${rema.data-dir}") String dataDir) {
        return new BibleText(BibleText.Version.valueOf(version), Path.of(dataDir, "bible"));
    }

    @Bean
    CardGenerator cardGenerator(OpenAIClient openai, BibleText bible,
                                @Value("${rema.model}") String model,
                                @Value("${rema.effort}") String effort) {
        return new CardGenerator(openai, model, ReasoningEffort.of(effort), new ScriptureVerifier(bible));
    }
}
