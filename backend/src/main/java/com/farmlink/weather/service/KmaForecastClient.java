package com.farmlink.weather.service;

import com.farmlink.weather.WeatherProperties;
import com.farmlink.weather.domain.ForecastException;
import com.farmlink.weather.domain.ForecastRow;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public class KmaForecastClient implements ForecastClient {

  private static final int NUM_OF_ROWS = 1000;
  private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
  private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HHmm");
  private static final DateTimeFormatter DATE_TIME_FORMAT =
      DateTimeFormatter.ofPattern("yyyyMMddHHmm");

  private final WeatherProperties properties;
  private final HttpClient httpClient;
  private final JsonMapper jsonMapper = JsonMapper.shared();

  public KmaForecastClient(WeatherProperties properties) {
    this.properties = properties;
    this.httpClient =
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
  }

  @Override
  public List<ForecastRow> fetch(int nx, int ny, LocalDateTime baseAt) {
    List<ForecastRow> rows = new ArrayList<>();
    int pageNo = 1;
    Page page;
    do {
      page = parse(send(request(nx, ny, baseAt, pageNo)));
      if (page.rows().isEmpty()) {
        throw new ForecastException("빈 응답");
      }
      rows.addAll(page.rows());
      pageNo++;
    } while (rows.size() < page.totalCount());
    return rows;
  }

  private HttpRequest request(int nx, int ny, LocalDateTime baseAt, int pageNo) {
    String query =
        "serviceKey=%s&dataType=JSON&numOfRows=%d&pageNo=%d&base_date=%s&base_time=%s&nx=%d&ny=%d"
            .formatted(
                properties.serviceKey(),
                NUM_OF_ROWS,
                pageNo,
                baseAt.format(DATE_FORMAT),
                baseAt.format(TIME_FORMAT),
                nx,
                ny);
    try {
      return HttpRequest.newBuilder(URI.create(properties.baseUrl() + "/getVilageFcst?" + query))
          .build();
    } catch (IllegalArgumentException e) {
      throw failure(e);
    }
  }

  private String send(HttpRequest request) {
    CompletableFuture<HttpResponse<String>> future =
        httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    long limitMs = (long) properties.connectTimeoutMs() + properties.readTimeoutMs();
    try {
      HttpResponse<String> response = future.get(limitMs, TimeUnit.MILLISECONDS);
      if (response.statusCode() != 200) {
        throw new ForecastException("HTTP " + response.statusCode());
      }
      return response.body();
    } catch (TimeoutException e) {
      future.cancel(true);
      throw failure(e);
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      throw failure(e);
    } catch (ExecutionException e) {
      throw failure(e.getCause());
    }
  }

  private Page parse(String json) {
    try {
      JsonNode response = jsonMapper.readTree(json).required("response");
      String resultCode = response.required("header").required("resultCode").stringValue();
      if (!"00".equals(resultCode)) {
        throw new ForecastException(
            resultCode.matches("[0-9]{2}") ? "resultCode " + resultCode : "resultCode 형식 오류");
      }
      JsonNode body = response.required("body");
      List<ForecastRow> rows = new ArrayList<>();
      for (JsonNode item : body.required("items").required("item")) {
        rows.add(toRow(item));
      }
      return new Page(rows, body.required("totalCount").intValue());
    } catch (JacksonException | DateTimeException e) {
      throw failure(e);
    }
  }

  private static ForecastRow toRow(JsonNode item) {
    String fcstAt =
        item.required("fcstDate").stringValue() + item.required("fcstTime").stringValue();
    return new ForecastRow(
        item.required("category").stringValue(),
        LocalDateTime.parse(fcstAt, DATE_TIME_FORMAT),
        item.required("fcstValue").stringValue());
  }

  private static ForecastException failure(Throwable cause) {
    return new ForecastException(cause.getClass().getSimpleName());
  }

  private record Page(List<ForecastRow> rows, int totalCount) {}
}
