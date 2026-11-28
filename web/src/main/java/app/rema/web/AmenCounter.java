package app.rema.web;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 교회·날짜(한국 시간)별 아멘 수. data/amens.json 하나에 {교회 ID: {날짜: 수}}로 둔다.
 * 숫자만 저장한다. 누가 눌렀는지·기기·IP는 받지도 남기지도 않는다(같은 폰이 하루 한 번만 올리는 건 폰이 기억).
 */
@Component
public class AmenCounter {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public record Count(String date, int count) {}

    private final Path file;
    private final Clock clock;
    private final Map<String, Map<String, Integer>> counts;

    @Autowired
    public AmenCounter(@Value("${rema.data-dir}") String dataDir) throws IOException {
        this(dataDir, Clock.system(SermonService.SEOUL));
    }

    AmenCounter(String dataDir, Clock clock) throws IOException {
        this.file = Path.of(dataDir, "amens.json");
        this.clock = clock;
        this.counts = Files.exists(file)
                ? JSON.readValue(file.toFile(), new TypeReference<TreeMap<String, Map<String, Integer>>>() {})
                : new TreeMap<>();
    }

    public synchronized Count today(String churchId) {
        String date = LocalDate.now(clock).toString();
        return new Count(date, counts.getOrDefault(churchId, Map.of()).getOrDefault(date, 0));
    }

    /** 오늘 수에 delta(+1 아멘, -1 취소)를 더한다. 0 밑으로는 내려가지 않는다 */
    public synchronized Count add(String churchId, int delta) {
        String date = LocalDate.now(clock).toString();
        Map<String, Integer> days = counts.computeIfAbsent(churchId, k -> new TreeMap<>());
        int count = Math.max(0, days.getOrDefault(date, 0) + delta);
        days.put(date, count);
        try {
            Files.createDirectories(file.getParent());
            JSON.writeValue(file.toFile(), counts);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new Count(date, count);
    }
}
