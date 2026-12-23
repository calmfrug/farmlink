package com.farmlink.perf;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.notification.PushProperties;
import com.farmlink.notification.VapidKeys;
import com.farmlink.notification.domain.PushMessage;
import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.domain.PushTarget;
import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.notification.service.PushChannel;
import com.farmlink.notification.service.PushOutboxSender;
import com.farmlink.notification.service.PushSubscriptionService;
import com.farmlink.notification.service.WebPushChannel;
import com.farmlink.support.MemberFixture;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariDataSource;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAccumulator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(
    properties = {
      "ADMIN_EMAIL=",
      "ADMIN_PASSWORD=",
      "spring.datasource.url=${PERF_JDBC_URL:}",
      "spring.datasource.username=root",
      "spring.datasource.password=root",
      "farmlink.upload-dir=build/perf-uploads"
    })
class PushSendPerfTest {

  private static final long POLL_MS = 30_000;
  private static final VapidKeys.Keys VAPID = VapidKeys.generate();
  private static final VapidKeys.Keys DEVICE = VapidKeys.generate();

  @Autowired JdbcTemplate jdbc;
  @Autowired HikariDataSource dataSource;
  @Autowired NotificationOutboxMapper mapper;
  @Autowired PushSubscriptionService subscriptions;
  @Autowired PushProperties properties;

  private final int rows = env("PERF_PUSH_ROWS", 17_000);
  private final int delayMs = env("PERF_PUSH_DELAY_MS", 100);
  private final int servers = env("PERF_PUSH_SERVERS", 1);
  private final boolean http = System.getenv("PERF_PUSH_HTTP") != null;
  private final Map<String, Integer> calls = new ConcurrentHashMap<>();
  private final Map<String, Integer> delivered = new ConcurrentHashMap<>();
  private final List<Long> deliveredAtMs = Collections.synchronizedList(new ArrayList<>());
  private volatile long startNanos;

  @DynamicPropertySource
  static void pushProperties(DynamicPropertyRegistry registry) {
    registry.add("farmlink.push.vapid-public-key", VAPID::publicKey);
    registry.add("farmlink.push.vapid-private-key", VAPID::privateKey);
    registry.add("farmlink.push.vapid-subject", () -> "mailto:ops@farmlink.test");
    String concurrency = System.getenv("PERF_PUSH_CONCURRENCY");
    if (concurrency != null) {
      registry.add("farmlink.push.concurrency", () -> concurrency);
    }
  }

  @Test
  @DisplayName("오전 9시 푸시 측정: 보낼 차례인 알림을 모두 보낼 때까지의 시간, 문장 수, 커넥션 수를 낸다")
  void measure() throws Exception {
    HttpServer server = http ? startServer() : null;
    String base =
        server == null
            ? "https://fcm.googleapis.com/fcm/send/"
            : "http://localhost:" + server.getAddress().getPort() + "/";
    seed(base);
    Clock clock = Clock.system(ZoneId.of("Asia/Seoul"));
    PushChannel web = http ? new WebPushChannel(properties, clock) : null;
    PushChannel channel = (target, message) -> send(web, target, message);
    LongAccumulator maxActive = new LongAccumulator(Long::max, 0);
    LongAccumulator maxWaiting = new LongAccumulator(Long::max, 0);
    ScheduledExecutorService sampler = Executors.newSingleThreadScheduledExecutor();
    sampler.scheduleAtFixedRate(
        () -> {
          maxActive.accumulate(dataSource.getHikariPoolMXBean().getActiveConnections());
          maxWaiting.accumulate(dataSource.getHikariPoolMXBean().getThreadsAwaitingConnection());
        },
        0,
        2,
        TimeUnit.MILLISECONDS);
    long questions = questions();
    startNanos = System.nanoTime();
    List<Long> firstCycles = Collections.synchronizedList(new ArrayList<>());
    try (ExecutorService pool = Executors.newFixedThreadPool(servers)) {
      List<Future<?>> running = new ArrayList<>();
      for (int i = 0; i < servers; i++) {
        PushOutboxSender sender =
            new PushOutboxSender(mapper, subscriptions, channel, properties, clock);
        running.add(pool.submit(() -> run(sender, firstCycles)));
      }
      for (Future<?> future : running) {
        future.get();
      }
    }
    long statements = questions() - questions;
    sampler.shutdownNow();
    if (server != null) {
      server.stop(0);
    }
    report(firstCycles, statements, maxActive.get(), maxWaiting.get());
    assertThat(delivered.values()).allMatch(count -> count == 1);
  }

  private Void run(PushOutboxSender sender, List<Long> firstCycles) throws InterruptedException {
    sender.sendPending();
    firstCycles.add(elapsedMs());
    while (count("PENDING") > 0) {
      Thread.sleep(POLL_MS);
      sender.sendPending();
    }
    return null;
  }

  private PushResult send(PushChannel web, PushTarget target, PushMessage message) {
    int call = calls.merge(message.tag(), 1, Integer::sum);
    PushResult result;
    if (web != null) {
      result = web.send(target, message);
    } else {
      sleep();
      result = PushResult.sent();
    }
    long id = Long.parseLong(message.tag().substring("notification-".length()));
    if (target.endpoint().endsWith("gone")) {
      return PushResult.gone();
    }
    if (id % 100 == 0 && call == 1) {
      return PushResult.retry("HTTP 503");
    }
    if (result.outcome() == PushResult.Outcome.SENT) {
      delivered.merge(message.tag(), 1, Integer::sum);
      deliveredAtMs.add(elapsedMs());
    }
    return result;
  }

  private void sleep() {
    try {
      Thread.sleep(delayMs);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private HttpServer startServer() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext(
        "/",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          sleep();
          exchange.sendResponseHeaders(201, -1);
          exchange.close();
        });
    server.start();
    return server;
  }

  private void seed(String base) {
    jdbc.update("DELETE FROM notification_outbox");
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM push_subscription");
    jdbc.update("DELETE FROM member WHERE email LIKE 'perf-push-%'");
    int members = (rows + 1) / 2;
    MemberFixture.insertMany(jdbc, "perf-push-", members, "ACTIVE");
    jdbc.update(
        "INSERT INTO push_subscription (member_id, endpoint, p256dh, auth, created_at, updated_at)"
            + " SELECT id, CONCAT(?, id, IF(id % 1000 = 7, 'gone', '')), ?,"
            + " 'AAAAAAAAAAAAAAAAAAAAAA', NOW(), NOW()"
            + " FROM member WHERE email LIKE 'perf-push-%'",
        base, DEVICE.publicKey());
    for (String type : List.of("WORK_REMINDER", "WEATHER_ALERT")) {
      jdbc.update(
          "INSERT INTO notification (member_id, type, message, created_at)"
              + " SELECT id, ?, '내일 작업이 있습니다.', NOW() FROM member"
              + " WHERE email LIKE 'perf-push-%' ORDER BY id LIMIT ?",
          type, type.equals("WORK_REMINDER") ? members : rows - members);
    }
    jdbc.update(
        "INSERT INTO notification_outbox (notification_id, member_id, type, send_after,"
            + " next_attempt_at, created_at) SELECT id, member_id, type,"
            + " NOW() - INTERVAL 1 MINUTE, NOW() - INTERVAL 1 MINUTE, NOW()"
            + " FROM notification ORDER BY id");
  }

  private void report(List<Long> firstCycles, long statements, long maxActive, long maxWaiting)
      throws Exception {
    List<Long> times = new ArrayList<>(deliveredAtMs);
    Collections.sort(times);
    String line =
        ("label=%s http=%s delay_ms=%d servers=%d rows=%d first_cycle_ms=%s p50_ms=%d p95_ms=%d"
                + " last_ms=%d calls=%d delivered=%d duplicated=%d sent=%d skipped=%d failed=%d"
                + " statements=%d max_active=%d max_waiting=%d%n")
            .formatted(
                System.getenv().getOrDefault("PERF_LABEL", "unlabeled"),
                http,
                delayMs,
                servers,
                rows,
                firstCycles,
                times.get(rows / 2),
                times.get(Math.min((int) Math.ceil(rows * 0.95), times.size()) - 1),
                times.get(times.size() - 1),
                calls.values().stream().mapToInt(Integer::intValue).sum(),
                delivered.size(),
                delivered.values().stream().filter(count -> count > 1).count(),
                count("SENT"),
                count("SKIPPED"),
                count("FAILED"),
                statements,
                maxActive,
                maxWaiting);
    System.out.print(line);
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-push"));
    Files.createDirectories(dir);
    Files.writeString(
        dir.resolve(System.getenv().getOrDefault("PERF_LABEL", "unlabeled") + ".txt"), line);
  }

  private long elapsedMs() {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
  }

  private int count(String status) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification_outbox WHERE status = ?", Integer.class, status);
  }

  private long questions() {
    return jdbc.queryForObject(
        "SELECT variable_value FROM performance_schema.global_status"
            + " WHERE variable_name = 'Questions'",
        Long.class);
  }

  private static int env(String name, int fallback) {
    return Integer.parseInt(System.getenv().getOrDefault(name, String.valueOf(fallback)));
  }
}
