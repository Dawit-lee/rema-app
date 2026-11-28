package app.rema.web;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** MVP용 파일 저장소. 설교 한 편당 JSON 파일 하나. 나중에 Postgres로 바꾼다. */
@Component
public class SermonStore {

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final Path dir;
    private final Map<String, Sermon> sermons = new ConcurrentHashMap<>();

    public SermonStore(@Value("${rema.data-dir}") String dataDir) throws IOException {
        this.dir = Path.of(dataDir, "sermons");
        Files.createDirectories(dir);
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(p -> p.toString().endsWith(".json")).forEach(p -> {
                try {
                    Sermon sermon = JSON.readValue(p.toFile(), Sermon.class);
                    // 서버가 처리 도중 꺼졌던 설교는 실패로 표시
                    sermons.put(sermon.id(), sermon.status().inProgress()
                            ? sermon.failed("서버가 다시 시작되어 처리가 중단되었습니다") : sermon);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
    }

    public void save(Sermon sermon) {
        sermons.put(sermon.id(), sermon);
        try {
            JSON.writeValue(dir.resolve(sermon.id() + ".json").toFile(), sermon);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Optional<Sermon> find(String id) {
        return Optional.ofNullable(sermons.get(id));
    }

    /** 최근 등록 순 */
    public List<Sermon> all() {
        return sermons.values().stream()
                .sorted(Comparator.comparing(Sermon::createdAt).reversed())
                .toList();
    }

    /** 이 유튜브 영상으로 이미 카드를 만들었는지(또는 만드는 중인지) */
    public boolean hasVideo(String videoId) {
        return sermons.values().stream()
                .anyMatch(s -> videoId.equals(s.videoId()) && s.status() != Sermon.Status.FAILED);
    }

    /** 기본 교회 ID. churchId가 없는 설교는 이 교회 것이다 (교회 정보가 없으면 null) */
    private volatile String primaryId;

    void setPrimaryId(String id) {
        this.primaryId = id;
    }

    public String primaryId() {
        return primaryId;
    }

    /** 이 교회 설교, 최근 등록 순. null이면 기본 교회 */
    public List<Sermon> of(String churchId) {
        String owner = churchId == null ? primaryId : churchId;
        return all().stream()
                .filter(s -> Objects.equals(s.churchId() == null ? primaryId : s.churchId(), owner))
                .toList();
    }

    /** 이번 주 말씀 = 이 교회에서 가장 최근에 완료된 카드. null이면 기본 교회 */
    public Optional<Sermon> current(String churchId) {
        return of(churchId).stream().filter(s -> s.status() == Sermon.Status.DONE).findFirst();
    }
}
