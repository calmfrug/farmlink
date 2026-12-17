package com.farmlink.weather.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.farmlink.weather.WeatherProperties;
import com.farmlink.weather.domain.ForecastException;
import com.farmlink.weather.domain.ForecastRow;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class KmaForecastClientTest {

  private static final String KEY = "test%2Bkey%3D";
  private static final LocalDateTime BASE_AT = LocalDateTime.of(2026, 12, 17, 2, 0);

  private HttpServer server;

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  @DisplayName("[WTH-01] totalCount가 한 쪽을 넘으면 모든 쪽을 합쳐 돌려주고 요청에 키와 발표·격자 값이 있다")
  void combinesAllPages() throws Exception {
    List<String> queries = new CopyOnWriteArrayList<>();
    AtomicInteger calls = new AtomicInteger();
    String baseUrl =
        start(exchange -> {
          queries.add(exchange.getRequestURI().getRawQuery());
          String body =
              calls.incrementAndGet() == 1
                  ? response(List.of(item("TMP", "0600", "20")), 2)
                  : response(List.of(item("POP", "0600", "10")), 2);
          respond(exchange, 200, body);
        });

    List<ForecastRow> rows = client(baseUrl, KEY, 3000, 5000).fetch(60, 127, BASE_AT);

    assertThat(rows)
        .containsExactly(
            new ForecastRow("TMP", LocalDateTime.of(2026, 12, 17, 6, 0), "20"),
            new ForecastRow("POP", LocalDateTime.of(2026, 12, 17, 6, 0), "10"));
    assertThat(queries).hasSize(2);
    assertThat(queries.get(0))
        .contains("serviceKey=" + KEY)
        .doesNotContain("%252B")
        .contains("base_date=20261217")
        .contains("base_time=0200")
        .contains("nx=60")
        .contains("ny=127")
        .contains("dataType=JSON")
        .contains("numOfRows=1000")
        .contains("pageNo=1");
    assertThat(queries.get(1)).contains("pageNo=2");
  }

  @Test
  @DisplayName("[WTH-01] resultCode가 00이 아니고 body가 없어도 ForecastException이고 메시지에 키가 없다")
  void nonZeroResultCodeThrows() throws Exception {
    String baseUrl =
        start(exchange ->
            respond(
                exchange,
                200,
                "{\"response\":{\"header\":{\"resultCode\":\"03\",\"resultMsg\":\"NODATA_ERROR\"}}}"));

    Throwable thrown = fetchFailure(baseUrl, KEY, 3000, 5000);

    assertThat(thrown).isInstanceOf(ForecastException.class);
    assertThat(thrown.getMessage()).isEqualTo("resultCode 03").doesNotContain(KEY);
    assertThat(thrown.getCause()).isNull();
  }

  @Test
  @DisplayName("[WTH-01] HTTP 500 응답이면 ForecastException이고 메시지에 키가 없다")
  void httpErrorThrows() throws Exception {
    String baseUrl = start(exchange -> respond(exchange, 500, "server error"));

    Throwable thrown = fetchFailure(baseUrl, KEY, 3000, 5000);

    assertThat(thrown).isInstanceOf(ForecastException.class);
    assertThat(thrown.getMessage()).isEqualTo("HTTP 500").doesNotContain(KEY);
    assertThat(thrown.getCause()).isNull();
  }

  @Test
  @DisplayName("[WTH-01] 응답 헤더 전에 읽기 시간이 지나면 ForecastException이고 메시지에 키가 없다")
  void headerTimeoutThrows() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    String baseUrl =
        start(exchange -> {
          try {
            release.await(10, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          } finally {
            exchange.close();
          }
        });
    try {
      Throwable thrown =
          assertTimeoutPreemptively(
              Duration.ofSeconds(5), () -> fetchFailure(baseUrl, KEY, 100, 200));

      assertThat(thrown).isInstanceOf(ForecastException.class);
      assertThat(thrown.getMessage()).isNotBlank().doesNotContain(KEY);
      assertThat(thrown.getCause()).isNull();
    } finally {
      release.countDown();
    }
  }

  @Test
  @DisplayName("[WTH-01] 응답 본문 도중 읽기 시간이 지나면 ForecastException이고 메시지에 키가 없다")
  void bodyTimeoutThrows() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    String baseUrl =
        start(exchange -> {
          try {
            exchange.sendResponseHeaders(200, 1000);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            release.await(10, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          } catch (IOException e) {
            exchange.close();
          } finally {
            exchange.close();
          }
        });
    try {
      Throwable thrown =
          assertTimeoutPreemptively(
              Duration.ofSeconds(5), () -> fetchFailure(baseUrl, KEY, 100, 200));

      assertThat(thrown).isInstanceOf(ForecastException.class);
      assertThat(thrown.getMessage()).isNotBlank().doesNotContain(KEY);
      assertThat(thrown.getCause()).isNull();
    } finally {
      release.countDown();
    }
  }

  @Test
  @DisplayName("[WTH-01] 깨진 JSON 응답이면 원인을 붙이지 않고 메시지에 키와 본문 표식이 없는 ForecastException이다")
  void brokenJsonThrows() throws Exception {
    String marker = "BODY_MARKER";
    String baseUrl = start(exchange -> respond(exchange, 200, "{\"response\":" + marker + "}"));

    Throwable thrown = fetchFailure(baseUrl, KEY, 3000, 5000);

    assertThat(thrown).isInstanceOf(ForecastException.class);
    assertThat(thrown.getMessage()).isNotBlank().doesNotContain(KEY).doesNotContain(marker);
    assertThat(thrown.getCause()).isNull();
  }

  @Test
  @DisplayName("[WTH-01] 두 자리 숫자가 아닌 resultCode면 표식이 메시지에 없는 ForecastException이다")
  void nonTwoDigitResultCodeThrows() throws Exception {
    String marker = "CODE_MARKER";
    String baseUrl =
        start(exchange ->
            respond(
                exchange,
                200,
                "{\"response\":{\"header\":{\"resultCode\":\""
                    + marker
                    + "\",\"resultMsg\":\"ERROR\"}}}"));

    Throwable thrown = fetchFailure(baseUrl, KEY, 3000, 5000);

    assertThat(thrown).isInstanceOf(ForecastException.class);
    assertThat(thrown.getMessage()).isNotBlank().doesNotContain(KEY).doesNotContain(marker);
    assertThat(thrown.getCause()).isNull();
  }

  @Test
  @DisplayName("[WTH-01] totalCount보다 행이 적은 채 빈 쪽이 오면 두 번 호출하고 ForecastException이고 메시지에 키가 없다")
  void emptyPageBeforeTotalCountThrows() throws Exception {
    AtomicInteger calls = new AtomicInteger();
    String baseUrl =
        start(exchange -> {
          String body =
              calls.incrementAndGet() == 1
                  ? response(List.of(item("TMP", "0600", "20")), 2)
                  : response(List.of(), 2);
          respond(exchange, 200, body);
        });

    Throwable thrown = fetchFailure(baseUrl, KEY, 3000, 5000);

    assertThat(thrown).isInstanceOf(ForecastException.class);
    assertThat(thrown.getMessage()).isNotBlank().doesNotContain(KEY);
    assertThat(thrown.getCause()).isNull();
    assertThat(calls).hasValue(2);
  }

  @Test
  @DisplayName("[WTH-01] 쪽 수가 상한을 넘어도 totalCount에 닿지 않으면 10번 호출하고 ForecastException이다")
  void moreThanTenPagesThrows() throws Exception {
    AtomicInteger calls = new AtomicInteger();
    String baseUrl =
        start(exchange -> {
          calls.incrementAndGet();
          respond(exchange, 200, response(List.of(item("TMP", "0600", "20")), 100000));
        });

    Throwable thrown =
        assertTimeoutPreemptively(
            Duration.ofSeconds(3), () -> fetchFailure(baseUrl, KEY, 3000, 5000));

    assertThat(thrown).isInstanceOf(ForecastException.class);
    assertThat(thrown.getMessage()).isNotBlank().doesNotContain(KEY);
    assertThat(calls).hasValue(10);
  }

  @Test
  @DisplayName("[WTH-01] totalCount가 0인 빈 응답은 성공이 아니라 ForecastException이다")
  void emptyResponseThrows() throws Exception {
    String baseUrl = start(exchange -> respond(exchange, 200, response(List.of(), 0)));

    assertThat(fetchFailure(baseUrl, KEY, 3000, 5000)).isInstanceOf(ForecastException.class);
  }

  @Test
  @DisplayName("[WTH-01] 응답 필드가 없거나 타입이 다르면 NullPointerException이 아니라 ForecastException이다")
  void missingOrWrongTypedFieldsThrow() throws Exception {
    AtomicReference<String> body = new AtomicReference<>();
    String baseUrl = start(exchange -> respond(exchange, 200, body.get()));
    List<String> invalidBodies =
        List.of(
            "{}",
            "",
            "[]",
            "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":\"\",\"totalCount\":1}}}",
            response(List.of("1"), 1),
            response(List.of(item("TMP", "9999", "20")), 1),
            "{\"response\":{\"header\":{\"resultCode\":\"00\"}}}",
            "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":{\"item\":[]},\"totalCount\":\"many\"}}}",
            "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":{\"item\":[{\"category\":\"TMP\",\"fcstDate\":\"20261217\",\"fcstTime\":\"0600\"}]},\"totalCount\":1}}}",
            "{\"response\":{\"header\":{\"resultCode\":null}}}",
            "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":{\"item\":[{\"category\":null,\"fcstDate\":\"20261217\",\"fcstTime\":\"0600\",\"fcstValue\":\"20\"}]},\"totalCount\":1}}}",
            "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":{\"item\":[{\"category\":\"TMP\",\"fcstDate\":null,\"fcstTime\":\"0600\",\"fcstValue\":\"20\"}]},\"totalCount\":1}}}",
            "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":{\"item\":[{\"category\":\"TMP\",\"fcstDate\":\"20261217\",\"fcstTime\":null,\"fcstValue\":\"20\"}]},\"totalCount\":1}}}",
            "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":{\"item\":[{\"category\":\"TMP\",\"fcstDate\":\"20261217\",\"fcstTime\":\"0600\",\"fcstValue\":null}]},\"totalCount\":1}}}",
            "{\"response\":{\"header\":{\"resultCode\":\"00\"},\"body\":{\"items\":{\"item\":[{\"category\":\"TMP\",\"fcstDate\":\"20261217\",\"fcstTime\":\"0600\",\"fcstValue\":\"20\"}]},\"totalCount\":null}}}");

    for (String invalid : invalidBodies) {
      body.set(invalid);
      Throwable thrown = fetchFailure(baseUrl, KEY, 3000, 5000);

      assertThat(thrown).isInstanceOf(ForecastException.class);
    }
  }

  @Test
  @DisplayName("[WTH-01] 서비스 키에 URI에 못 넣는 문자가 있어도 원인과 키를 남기지 않는 ForecastException이다")
  void invalidUriKeyThrowsWithoutLeakingKey() throws Exception {
    String baseUrl = start(exchange -> respond(exchange, 200, response(List.of(), 0)));
    String badKey = "bad key";

    Throwable thrown = fetchFailure(baseUrl, badKey, 3000, 5000);

    assertThat(thrown).isInstanceOf(ForecastException.class);
    assertThat(thrown.getMessage()).isNotBlank().doesNotContain(badKey);
    assertThat(thrown.getCause()).isNull();
  }

  private Throwable fetchFailure(String baseUrl, String key, int connectMs, int readMs) {
    return catchThrowable(() -> client(baseUrl, key, connectMs, readMs).fetch(60, 127, BASE_AT));
  }

  private static KmaForecastClient client(String baseUrl, String key, int connectMs, int readMs) {
    return new KmaForecastClient(properties(baseUrl, key, connectMs, readMs));
  }

  private static WeatherProperties properties(
      String baseUrl, String key, int connectMs, int readMs) {
    return new WeatherProperties(baseUrl, key, connectMs, readMs, 1000);
  }

  private String start(HttpHandler handler) throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", handler);
    server.start();
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/service";
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  private static String response(List<String> items, int totalCount) {
    return "{\"response\":{\"header\":{\"resultCode\":\"00\",\"resultMsg\":\"NORMAL_SERVICE\"},"
        + "\"body\":{\"dataType\":\"JSON\",\"items\":{\"item\":["
        + String.join(",", items)
        + "]},\"pageNo\":1,\"numOfRows\":1000,\"totalCount\":"
        + totalCount
        + "}}}";
  }

  private static String item(String category, String fcstTime, String value) {
    return "{\"baseDate\":\"20261217\",\"baseTime\":\"0200\",\"category\":\""
        + category
        + "\",\"fcstDate\":\"20261217\",\"fcstTime\":\""
        + fcstTime
        + "\",\"fcstValue\":\""
        + value
        + "\",\"nx\":60,\"ny\":127}";
  }
}
