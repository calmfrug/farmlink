package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.batch.service.DailyBatchSuccessSignal;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class DailyBatchSuccessSignalTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-08-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate YESTERDAY = LocalDate.of(2031, 7, 31);
  private static final String SECRET = "secret-id";

  private final List<String> requests = new CopyOnWriteArrayList<>();
  private volatile int responseStatus = 200;
  private HttpServer server;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          String body = new String(exchange.getRequestBody().readAllBytes());
          requests.add(
              "%s %s %s [%s]"
                  .formatted(
                      exchange.getRequestMethod(),
                      exchange.getRequestURI(),
                      exchange.getRequestHeaders().getFirst("User-Agent"),
                      body));
          exchange.sendResponseHeaders(responseStatus, -1);
          exchange.close();
        });
    server.start();
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  @Test
  @DisplayName("[BAT-01] 어제 기준일이면 환경 변수로 받은 주소를 본문과 버전 정보 없이 한 번 부른다")
  void sendsForYesterday() {
    new ApplicationContextRunner()
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withPropertyValues("spring.profiles.active=prod", "DAILY_BATCH_PING_URL=" + url())
        .withBean(Clock.class, () -> CLOCK)
        .withBean(DailyBatchSuccessSignal.class)
        .run(context -> context.getBean(DailyBatchSuccessSignal.class).send(YESTERDAY).join());

    assertThat(requests).containsExactly("GET /" + SECRET + " ping []");
  }

  @Test
  @DisplayName("[BAT-01] 어제가 아닌 기준일이거나 주소가 비었으면 부르지 않는다")
  void skipsOtherDatesAndBlankUrl() {
    new DailyBatchSuccessSignal(CLOCK, url()).send(YESTERDAY.minusDays(1)).join();
    new DailyBatchSuccessSignal(CLOCK, "").send(YESTERDAY).join();

    assertThat(requests).isEmpty();
  }

  @Test
  @DisplayName("[BAT-01] 신호가 거절되거나 연결되지 않거나 주소가 틀려도 예외 없이 끝나고 주소를 로그에 남기지 않는다")
  void failureIsLoggedWithoutUrl(CapturedOutput output) {
    responseStatus = 500;
    new DailyBatchSuccessSignal(CLOCK, url()).send(YESTERDAY).join();
    server.stop(0);
    new DailyBatchSuccessSignal(CLOCK, url()).send(YESTERDAY).join();
    new DailyBatchSuccessSignal(CLOCK, "https://bad host/" + SECRET).send(YESTERDAY).join();

    assertThat(output)
        .contains("reason=HTTP 500", "reason=ConnectException", "reason=주소 형식 오류")
        .doesNotContain(SECRET, "127.0.0.1");
  }

  private String url() {
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/" + SECRET;
  }
}
