import java.io.IOException;
import java.io.PrintWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 下单链路压测器（单文件，JDK 21 直接跑，不用装 JMeter）。
 *
 * <pre>
 * java tools/loadtest/OrderLoadTest.java --total 2000 --concurrency 50
 * </pre>
 *
 * 为什么自己写而不是 JMeter：
 * 1. 本机没装 JMeter，也不想为了压测装一整套 GUI 工具；
 * 2. 单文件零依赖，`java Xxx.java` 就能跑，谁拿到仓库都能复现同一组数字；
 * 3. 结果要看「业务码分布」——抢购场景下 42001 售罄是**预期结果**，不是错误，
 *    JMeter 的聚合报告区分不了这点，得自己按 code 分类统计。
 *
 * 只做两件事：登录一次 -> 并发打 N 个「创建订单」请求，最后统计延迟分位与业务码分布。
 */
public class OrderLoadTest {

    private static final Pattern TOKEN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern CODE = Pattern.compile("\"code\"\\s*:\\s*(-?\\d+)");
    private static final Pattern MESSAGE = Pattern.compile("\"message\"\\s*:\\s*\"([^\"]*)\"");

    public static void main(String[] args) throws Exception {
        Map<String, String> opt = parseArgs(args);
        String base = opt.getOrDefault("base", "http://127.0.0.1:8083");
        int total = Integer.parseInt(opt.getOrDefault("total", "200"));
        int concurrency = Integer.parseInt(opt.getOrDefault("concurrency", "50"));
        long skuId = Long.parseLong(opt.getOrDefault("sku", "1"));
        long pointId = Long.parseLong(opt.getOrDefault("point", "1"));
        int qty = Integer.parseInt(opt.getOrDefault("qty", "1"));
        int warmup = Integer.parseInt(opt.getOrDefault("warmup", "30"));
        String phone = opt.getOrDefault("phone", "13800000001");
        String password = opt.getOrDefault("password", "123456");
        String csv = opt.get("csv");

        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        String token = login(client, base, phone, password);
        System.out.printf("登录成功 user=%s token=%d 字符%n", phone, token.length());
        System.out.printf("目标 %s  SKU=%d 自提点=%d 数量=%d  总请求=%d 并发=%d%n",
                base, skuId, pointId, qty, total, concurrency);

        // 预热走 preview（只读），不消耗库存，避免把抢购场景的库存提前吃掉
        warmup(client, base, token, pointId, skuId, qty, warmup);

        List<Sample> samples = run(client, base, token, pointId, skuId, qty, total, concurrency);
        report(samples, csv);
    }

    // ---------------------------------------------------------------- 请求

    private static String login(HttpClient client, String base, String phone, String password) throws Exception {
        String body = "{\"phone\":\"" + phone + "\",\"password\":\"" + password + "\"}";
        HttpResponse<String> resp = client.send(
                HttpRequest.newBuilder(URI.create(base + "/api/c/auth/login"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        Matcher m = TOKEN.matcher(resp.body());
        if (resp.statusCode() != 200 || !m.find()) {
            throw new IllegalStateException("登录失败 HTTP " + resp.statusCode() + " " + resp.body());
        }
        return m.group(1);
    }

    private static void warmup(HttpClient client, String base, String token,
                               long pointId, long skuId, int qty, int times) throws InterruptedException {
        if (times <= 0) {
            return;
        }
        String body = previewBody(pointId, skuId, qty);
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        CountDownLatch done = new CountDownLatch(times);
        for (int i = 0; i < times; i++) {
            pool.submit(() -> {
                try {
                    client.send(HttpRequest.newBuilder(URI.create(base + "/api/c/orders/preview"))
                                    .header("Content-Type", "application/json")
                                    .header("Authorization", "Bearer " + token)
                                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                                    .build(),
                            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                } catch (Exception ignored) {
                    // 预热阶段异常不计入统计
                } finally {
                    done.countDown();
                }
            });
        }
        done.await();
        pool.shutdown();
        System.out.println("预热完成（preview x " + times + "）");
    }

    private static List<Sample> run(HttpClient client, String base, String token, long pointId,
                                    long skuId, int qty, int total, int concurrency) throws InterruptedException {
        ConcurrentLinkedQueue<Sample> samples = new ConcurrentLinkedQueue<>();
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        AtomicInteger seq = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(total);

        for (int i = 0; i < total; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                seq.incrementAndGet();
                samples.add(once(client, base, token, pointId, skuId, qty));
                done.countDown();
            });
        }

        long t0 = System.nanoTime();
        start.countDown();
        done.await();
        long elapsed = System.nanoTime() - t0;
        pool.shutdown();

        System.out.printf("全部请求完成，墙钟耗时 %.2f s，吞吐 %.0f req/s%n",
                elapsed / 1e9, total / (elapsed / 1e9));
        return new ArrayList<>(samples);
    }

    private static Sample once(HttpClient client, String base, String token, long pointId, long skuId, int qty) {
        // 每个请求一个独立幂等键，等于「不同用户各自提交一次」
        String body = "{\"pointId\":" + pointId
                + ",\"requestId\":\"" + UUID.randomUUID() + "\""
                + ",\"items\":[{\"skuId\":" + skuId + ",\"quantity\":" + qty + "}]}";
        long t0 = System.nanoTime();
        try {
            HttpResponse<String> resp = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/c/orders"))
                            .timeout(Duration.ofSeconds(30))
                            .header("Content-Type", "application/json")
                            .header("Authorization", "Bearer " + token)
                            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long cost = System.nanoTime() - t0;
            String json = resp.body();
            Matcher cm = CODE.matcher(json);
            int code = cm.find() ? Integer.parseInt(cm.group(1)) : -1;
            Matcher mm = MESSAGE.matcher(json);
            String message = mm.find() ? mm.group(1) : "";
            return new Sample(cost, resp.statusCode(), code, message);
        } catch (IOException | InterruptedException e) {
            long cost = System.nanoTime() - t0;
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return new Sample(cost, -1, -2, e.getClass().getSimpleName());
        }
    }

    // ---------------------------------------------------------------- 统计

    private record Sample(long nanos, int httpStatus, int code, String message) {
    }

    private static void report(List<Sample> samples, String csvPath) throws IOException {
        long[] latencies = samples.stream().mapToLong(Sample::nanos).sorted().toArray();
        int n = latencies.length;

        long success = samples.stream().filter(s -> s.code() == 0).count();
        long soldOut = samples.stream().filter(s -> s.code() == 42001).count();
        long repeat = samples.stream().filter(s -> s.code() == 40900 || s.code() == 42004).count();
        long failed = samples.stream().filter(s -> s.code() != 0 && s.code() != 42001
                && s.code() != 40900 && s.code() != 42004).count();

        Map<String, Integer> codeHist = new TreeMap<>();
        samples.forEach(s -> codeHist.merge(s.code() + " " + trim(s.message()), 1, Integer::sum));

        System.out.println();
        System.out.println("================ 结果 ================");
        System.out.printf("总请求        %,d%n", n);
        System.out.printf("成功 (code 0) %,d  (%.1f%%)%n", success, 100.0 * success / n);
        System.out.printf("售罄 (42001)  %,d  (%.1f%%)  <- 抢购场景下这是预期结果%n", soldOut, 100.0 * soldOut / n);
        System.out.printf("重复 (40900/42004) %,d%n", repeat);
        System.out.printf("其他失败      %,d  (%.1f%%)  <- 这一列必须是 0%%%n", failed, 100.0 * failed / n);
        System.out.println();
        System.out.printf("P50   %8.1f ms%n", pct(latencies, 50) / 1e6);
        System.out.printf("P90   %8.1f ms%n", pct(latencies, 90) / 1e6);
        System.out.printf("P95   %8.1f ms%n", pct(latencies, 95) / 1e6);
        System.out.printf("P99   %8.1f ms%n", pct(latencies, 99) / 1e6);
        System.out.printf("MAX   %8.1f ms%n", latencies[n - 1] / 1e6);
        System.out.println();
        System.out.println("业务码分布：");
        codeHist.forEach((k, v) -> System.out.printf("  %-28s %d%n", k, v));

        if (csvPath != null) {
            try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(Path.of(csvPath), StandardCharsets.UTF_8))) {
                out.println("latency_ms,http_status,biz_code");
                for (Sample s : samples) {
                    out.printf("%.3f,%d,%d%n", s.nanos() / 1e6, s.httpStatus(), s.code());
                }
            }
            System.out.println("原始样本已写入 " + csvPath);
        }
    }

    private static double pct(long[] sorted, double p) {
        int idx = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        return sorted[Math.max(idx, 0)];
    }

    private static String trim(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 18 ? s : s.substring(0, 18);
    }

    // ---------------------------------------------------------------- 参数

    private static String previewBody(long pointId, long skuId, int qty) {
        return "{\"pointId\":" + pointId + ",\"requestId\":\"warmup\",\"items\":[{\"skuId\":"
                + skuId + ",\"quantity\":" + qty + "}]}";
    }

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> map = new TreeMap<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (!a.startsWith("--")) {
                continue;
            }
            String key = a.substring(2);
            if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                map.put(key, args[++i]);
            } else {
                map.put(key, "true");
            }
        }
        return map;
    }
}
