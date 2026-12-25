package com.farmlink.notification.service;

import com.farmlink.notification.PushProperties;
import com.farmlink.notification.domain.PushMessage;
import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.domain.PushTarget;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Security;
import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import nl.martijndwars.webpush.AbstractPushService;
import nl.martijndwars.webpush.Encoding;
import nl.martijndwars.webpush.HttpRequest;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.Utils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.jose4j.lang.JoseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

public class WebPushChannel implements PushChannel {

  private static final int TTL_SECONDS = 86400;
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
  private static final Logger log = LoggerFactory.getLogger(WebPushChannel.class);
  private static final int BAD_REQUEST = 400;
  private static final int FORBIDDEN = 403;
  private static final int TOO_MANY_REQUESTS = 429;
  private static final Duration DEFAULT_RETRY_AFTER = Duration.ofSeconds(60);
  private static final Duration MAX_RETRY_AFTER = Duration.ofHours(1);

  private final Service service;
  private final HttpClient httpClient;
  private final Clock clock;
  private final JsonMapper jsonMapper = JsonMapper.shared();

  public WebPushChannel(PushProperties properties, Clock clock) {
    this.clock = clock;
    ensureProvider();
    PublicKey publicKey;
    PrivateKey privateKey;
    boolean keyPairMatches;
    try {
      publicKey = Utils.loadPublicKey(properties.vapidPublicKey());
      privateKey = Utils.loadPrivateKey(properties.vapidPrivateKey());
      keyPairMatches = Utils.verifyKeyPair(privateKey, publicKey);
    } catch (GeneralSecurityException | RuntimeException e) {
      throw new IllegalStateException("VAPID 키를 읽을 수 없습니다.");
    }
    if (!keyPairMatches) {
      throw new IllegalStateException("VAPID 키 쌍이 서로 맞지 않습니다.");
    }
    if (!validSubject(properties.vapidSubject())) {
      throw new IllegalStateException("VAPID subject 형식이 올바르지 않습니다.");
    }
    service = new Service(publicKey, privateKey, properties.vapidSubject());
    httpClient =
        HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
  }

  @Override
  public PushResult send(PushTarget target, PushMessage message) {
    try {
      byte[] payload = jsonMapper.writeValueAsBytes(message);
      Notification notification =
          new Notification(target.endpoint(), target.p256dh(), target.auth(), payload, TTL_SECONDS);
      HttpRequest request = service.prepare(notification);
      java.net.http.HttpRequest.Builder builder =
          java.net.http.HttpRequest.newBuilder(URI.create(request.getUrl()))
              .timeout(REQUEST_TIMEOUT)
              .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(request.getBody()));
      request.getHeaders().forEach(builder::header);
      HttpResponse<InputStream> response =
          httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
      int status;
      try (InputStream ignored = response.body()) {
        status = response.statusCode();
      }
      if (status >= 200 && status < 300) {
        return PushResult.sent();
      }
      if (status == 404 || status == 410) {
        return PushResult.gone();
      }
      if (status == BAD_REQUEST) {
        return PushResult.rejected("HTTP " + status);
      }
      if (status == FORBIDDEN) {
        log.error("푸시 서비스가 403을 돌려줬습니다. VAPID 키를 확인하세요. host={}", target.host());
      }
      Duration retryAfter =
          response.headers().firstValue("Retry-After").map(this::parseRetryAfter).orElse(null);
      if (retryAfter == null && status == TOO_MANY_REQUESTS) {
        retryAfter = DEFAULT_RETRY_AFTER;
      }
      return PushResult.retry("HTTP " + status, retryAfter);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return PushResult.retry(e.getClass().getSimpleName());
    } catch (Exception e) {
      return PushResult.retry(e.getClass().getSimpleName());
    }
  }

  private Duration parseRetryAfter(String value) {
    try {
      Duration wait =
          value.matches("\\d+")
              ? Duration.ofSeconds(Long.parseLong(value))
              : Duration.between(
                  clock.instant(),
                  ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
      if (wait.isNegative()) {
        return Duration.ZERO;
      }
      return wait.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : wait;
    } catch (NumberFormatException | DateTimeParseException e) {
      return null;
    }
  }

  private static void ensureProvider() {
    if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
      Security.addProvider(new BouncyCastleProvider());
    }
  }

  private static boolean validSubject(String subject) {
    return subject != null && (subject.startsWith("mailto:") || subject.startsWith("https:"));
  }

  private static final class Service extends AbstractPushService<Service> {

    Service(PublicKey publicKey, PrivateKey privateKey, String subject) {
      setPublicKey(publicKey);
      setPrivateKey(privateKey);
      setSubject(subject);
    }

    HttpRequest prepare(Notification notification)
        throws GeneralSecurityException, IOException, JoseException {
      return prepareRequest(notification, Encoding.AES128GCM);
    }
  }
}
