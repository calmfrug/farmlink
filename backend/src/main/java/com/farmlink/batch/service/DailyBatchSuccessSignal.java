package com.farmlink.batch.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class DailyBatchSuccessSignal {

  private static final Logger log = LoggerFactory.getLogger(DailyBatchSuccessSignal.class);
  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  private final Clock clock;
  private final String url;
  private final HttpClient httpClient = HttpClient.newHttpClient();

  public DailyBatchSuccessSignal(
      Clock clock, @Value("${farmlink.batch.success-ping-url}") String url) {
    this.clock = clock;
    this.url = url;
  }

  public CompletableFuture<Void> send(LocalDate targetDate) {
    if (url.isBlank() || !targetDate.equals(LocalDate.now(clock).minusDays(1))) {
      return CompletableFuture.completedFuture(null);
    }
    HttpRequest request;
    try {
      request =
          HttpRequest.newBuilder(URI.create(url))
              .timeout(TIMEOUT)
              .setHeader("User-Agent", "ping")
              .build();
    } catch (IllegalArgumentException e) {
      logFailure("주소 형식 오류");
      return CompletableFuture.completedFuture(null);
    }
    return httpClient
        .sendAsync(request, HttpResponse.BodyHandlers.discarding())
        .handle((response, failure) -> {
          if (failure != null) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            logFailure(cause.getClass().getSimpleName());
          } else if (response.statusCode() / 100 != 2) {
            logFailure("HTTP " + response.statusCode());
          }
          return null;
        });
  }

  private static void logFailure(String reason) {
    log.warn("일 배치 성공 신호를 보내지 못했습니다. 배치 결과는 그대로입니다. reason={}", reason);
  }
}
