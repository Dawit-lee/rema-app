import java.lang.management.ManagementFactory;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 레마 설교 처리와 같은 모양의 '기다리는 작업'을 실행기별로 돌려 완료 시간과 OS 스레드 수를 잰다.
 * 설교 1편 = 외부 프로세스 대기(내려받기) → 외부 프로세스 대기(받아쓰기) → HTTP 응답 대기(카드 생성).
 * 사용: java Bench.java <virtual|fixed10|platform> <동시 설교 수> <측정 횟수> <stub 포트>
 * 출력(TSV): jdk executor sermons run wall_ms peak_threads peak_pool_threads peak_reaper_threads failures
 */
public class Bench {
    static final String DOWNLOAD_SEC = "0.25", TRANSCRIBE_SEC = "1";
    static final int CARD_MS = 250;

    public static void main(String[] args) throws Exception {
        String kind = args[0];
        int sermons = Integer.parseInt(args[1]), runs = Integer.parseInt(args[2]), port = Integer.parseInt(args[3]);
        String jdk = System.getProperty("java.version");
        for (int run = 0; run <= runs; run++) { // run 0 = 워밍업, 버림
            long[] r = once(kind, sermons, port);
            if (run > 0) {
                System.out.printf("%s\t%s\t%d\t%d\t%d\t%d\t%d\t%d\t%d%n", jdk, kind, sermons, run, r[0], r[1], r[2], r[3], r[4]);
            }
        }
    }

    static ExecutorService executor(String kind) {
        return switch (kind) {
            case "virtual" -> Executors.newVirtualThreadPerTaskExecutor(); // 레마 SermonService와 같음
            case "fixed10" -> Executors.newFixedThreadPool(10);
            case "platform" -> Executors.newCachedThreadPool(); // 설교마다 일반 스레드
            default -> throw new IllegalArgumentException(kind);
        };
    }

    static long[] once(String kind, int sermons, int port) throws Exception {
        var mx = ManagementFactory.getThreadMXBean();
        Thread.sleep(300); // 앞 회차 스레드가 정리될 시간
        mx.resetPeakThreadCount();
        AtomicInteger peakPool = new AtomicInteger(), peakReaper = new AtomicInteger();
        var stop = new java.util.concurrent.atomic.AtomicBoolean();
        Thread sampler = Thread.ofPlatform().daemon().name("sampler").start(() -> {
            while (!stop.get()) {
                int pool = 0, reaper = 0;
                for (Thread t : Thread.getAllStackTraces().keySet()) { // 일반(OS) 스레드만 나온다
                    String n = t.getName();
                    if (n.startsWith("process reaper")) reaper++;
                    else if (n.startsWith("pool-") || n.startsWith("ForkJoinPool")) pool++;
                }
                peakPool.accumulateAndGet(pool, Math::max);
                peakReaper.accumulateAndGet(reaper, Math::max);
                try { Thread.sleep(20); } catch (InterruptedException e) { return; }
            }
        });
        AtomicInteger failures = new AtomicInteger();
        long start = System.nanoTime();
        try (ExecutorService ex = executor(kind)) {
            List<Future<?>> all = new ArrayList<>();
            for (int i = 0; i < sermons; i++) {
                all.add(ex.submit(() -> {
                    try {
                        waitProcess(DOWNLOAD_SEC);
                        waitProcess(TRANSCRIBE_SEC);
                        waitHttp(port);
                    } catch (Exception e) {
                        failures.incrementAndGet();
                    }
                }));
            }
            for (Future<?> f : all) f.get();
        }
        long wall = (System.nanoTime() - start) / 1_000_000;
        stop.set(true);
        sampler.join();
        return new long[] {wall, mx.getPeakThreadCount(), peakPool.get(), peakReaper.get(), failures.get()};
    }

    /** 앱의 whisper-cli 호출과 같은 방식: 출력은 버리고 끝날 때까지 waitFor. */
    static void waitProcess(String seconds) throws Exception {
        int code = new ProcessBuilder("sleep", seconds).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.INHERIT).start().waitFor();
        if (code != 0) throw new IllegalStateException("exit " + code);
    }

    /** OpenAI SDK(OkHttp)처럼 블로킹 소켓으로 응답을 기다린다. stub이 CARD_MS 뒤에 응답한다. */
    static void waitHttp(int port) throws Exception {
        var c = (HttpURLConnection) URI.create("http://127.0.0.1:" + port + "/?ms=" + CARD_MS).toURL().openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(30_000);
        try (var in = c.getInputStream()) {
            in.readAllBytes();
        }
        if (c.getResponseCode() != 200) throw new IllegalStateException("http " + c.getResponseCode());
    }
}
