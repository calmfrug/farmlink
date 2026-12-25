package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.farmlink.notification.domain.PushMessage;
import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.domain.PushTarget;
import com.farmlink.notification.service.WebPushChannel;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import nl.martijndwars.webpush.Utils;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.generators.HKDFBytesGenerator;
import org.bouncycastle.crypto.params.HKDFParameters;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.jose4j.jwt.JwtClaims;
import org.jose4j.jwt.consumer.JwtConsumer;
import org.jose4j.jwt.consumer.JwtConsumerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class WebPushChannelTest {

  private static final PushMessage MESSAGE =
      new PushMessage("farmlink", "지원이 수락되었습니다.", "notification-7", "/my/notifications");

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T00:00:00Z"), ZoneId.of("Asia/Seoul"));

  private HttpServer server;

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  @DisplayName("[NOT-04] WebPushChannel은 TTL 86400과 vapid 인증, aes128gcm 요청을 보내고 201을 SENT로 바꾼다")
  void sendsRequestWithHeadersAndMaps201ToSent() throws Exception {
    AtomicReference<String> method = new AtomicReference<>();
    AtomicReference<String> ttl = new AtomicReference<>();
    AtomicReference<String> authorization = new AtomicReference<>();
    AtomicReference<String> contentEncoding = new AtomicReference<>();
    AtomicReference<byte[]> body = new AtomicReference<>();
    String endpoint =
        start(exchange -> {
          method.set(exchange.getRequestMethod());
          ttl.set(exchange.getRequestHeaders().getFirst("TTL"));
          authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
          contentEncoding.set(exchange.getRequestHeaders().getFirst("Content-Encoding"));
          body.set(exchange.getRequestBody().readAllBytes());
          respond(exchange, 201);
        });

    PushResult result = channel().send(target(endpoint), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.SENT);
    assertThat(result.error()).isNull();
    assertThat(method.get()).isEqualTo("POST");
    assertThat(ttl.get()).isEqualTo("86400");
    assertThat(authorization.get()).startsWith("vapid ");
    assertThat(contentEncoding.get()).isEqualTo("aes128gcm");
    assertThat(body.get()).isNotEmpty();
  }

  @ParameterizedTest
  @ValueSource(ints = {404, 410})
  @DisplayName("[NOT-04] WebPushChannel은 응답 404와 410을 GONE으로 바꾼다")
  void maps404And410ToGone(int status) throws Exception {
    String endpoint = start(exchange -> respond(exchange, status));

    PushResult result = channel().send(target(endpoint), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.GONE);
    assertThat(result.error()).isNull();
  }

  @Test
  @DisplayName("[NOT-04] WebPushChannel은 응답 400을 다시 보내지 않을 REJECTED와 HTTP 상태 글로 바꾼다")
  void maps400ToRejected() throws Exception {
    String endpoint = start(exchange -> respond(exchange, 400));

    PushResult result = channel().send(target(endpoint), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.REJECTED);
    assertThat(result.error()).isEqualTo("HTTP 400");
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  @DisplayName("[NOT-04] WebPushChannel은 응답 403을 RETRY로 바꾸고 VAPID 키를 확인하라는 ERROR 로그를 host와 함께 남긴다")
  void maps403ToRetryWithErrorLog(CapturedOutput output) throws Exception {
    String endpoint = start(exchange -> respond(exchange, 403));

    PushResult result = channel().send(target(endpoint), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.RETRY);
    assertThat(result.error()).isEqualTo("HTTP 403");
    assertThat(output.getAll())
        .contains("ERROR")
        .contains("푸시 서비스가 403을 돌려줬습니다. VAPID 키를 확인하세요. host=127.0.0.1")
        .doesNotContain(endpoint);
  }

  @Test
  @DisplayName("[NOT-04] WebPushChannel은 응답 503을 RETRY와 HTTP 상태 글로 바꾼다")
  void maps503ToRetryWithHttpStatus() throws Exception {
    String endpoint = start(exchange -> respond(exchange, 503));

    PushResult result = channel().send(target(endpoint), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.RETRY);
    assertThat(result.error()).isEqualTo("HTTP 503");
  }

  @Test
  @DisplayName("[NOT-04] WebPushChannel은 302 리다이렉트를 따라가지 않고 RETRY로 바꾼다")
  void doesNotFollowRedirect() throws Exception {
    AtomicInteger targetRequests = new AtomicInteger();
    String endpoint =
        start(exchange -> {
          if ("/target".equals(exchange.getRequestURI().getPath())) {
            targetRequests.incrementAndGet();
            respond(exchange, 200);
            return;
          }
          exchange.getResponseHeaders().add("Location", "/target");
          respond(exchange, 302);
        });

    PushResult result = channel().send(target(endpoint), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.RETRY);
    assertThat(result.error()).isEqualTo("HTTP 302");
    assertThat(targetRequests).hasValue(0);
  }

  @Test
  @DisplayName("[NOT-04] WebPushChannel은 연결 예외를 예외 클래스 이름 RETRY로 바꾸고 오류 글에 endpoint를 남기지 않는다")
  void exceptionErrorDoesNotContainEndpoint() throws Exception {
    String endpoint = start(exchange -> respond(exchange, 200));
    server.stop(0);
    server = null;

    PushResult result = channel().send(target(endpoint), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.RETRY);
    assertThat(result.error()).isNotBlank().doesNotContain(endpoint).doesNotContain("127.0.0.1");
  }

  @Test
  @DisplayName("[NOT-04] WebPushChannel은 응답 헤더를 받으면 본문을 기다리지 않고 SENT를 돌려준다")
  void returnsAfterHeadersWithoutWaitingForBody() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    String endpoint =
        start(exchange -> {
          exchange.sendResponseHeaders(201, 1000);
          try {
            exchange.getResponseBody().write('x');
            exchange.getResponseBody().flush();
            release.await(30, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          } finally {
            exchange.close();
          }
        });
    WebPushChannel channel = channel();
    PushTarget target = target(endpoint);
    try {
      assertTimeoutPreemptively(
          Duration.ofSeconds(10),
          () -> {
            PushResult result = channel.send(target, MESSAGE);
            assertThat(result.outcome()).isEqualTo(PushResult.Outcome.SENT);
          });
    } finally {
      release.countDown();
    }
  }

  @Test
  @DisplayName("[NOT-04] WebPushChannel이 보낸 본문을 시험용 구독 개인 키로 풀면 JSON 네 값이 나온다")
  void decryptsPayloadWithSubscriptionPrivateKey() throws Exception {
    VapidKeys.Keys subscription = VapidKeys.generate();
    String auth = VapidKeys.auth();
    AtomicReference<byte[]> requestBody = new AtomicReference<>();
    String endpoint =
        start(exchange -> {
          requestBody.set(exchange.getRequestBody().readAllBytes());
          respond(exchange, 201);
        });

    PushResult result =
        channel().send(new PushTarget(endpoint, subscription.publicKey(), auth), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.SENT);
    byte[] plaintext = decrypt(requestBody.get(), subscription, auth);
    JsonNode json = JsonMapper.shared().readTree(plaintext);
    assertThat(json.get("title").asString()).isEqualTo(MESSAGE.title());
    assertThat(json.get("body").asString()).isEqualTo(MESSAGE.body());
    assertThat(json.get("tag").asString()).isEqualTo(MESSAGE.tag());
    assertThat(json.get("url").asString()).isEqualTo(MESSAGE.url());
  }

  @Test
  @DisplayName("[NOT-04] WebPushChannel의 VAPID JWT는 VAPID 공개 키로 검증되고 aud와 sub가 맞다")
  void signsVapidJwtWithSubjectAndAudience() throws Exception {
    VapidKeys.Keys vapid = VapidKeys.generate();
    AtomicReference<String> authorization = new AtomicReference<>();
    String endpoint =
        start(exchange -> {
          authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
          respond(exchange, 201);
        });

    PushResult result = channel(vapid).send(target(endpoint), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.SENT);
    String header = authorization.get();
    String token = header.substring("vapid t=".length(), header.indexOf(", k="));
    URI uri = URI.create(endpoint);
    String origin = uri.getScheme() + "://" + uri.getHost();
    JwtConsumer consumer =
        new JwtConsumerBuilder()
            .setVerificationKey(Utils.loadPublicKey(vapid.publicKey()))
            .setExpectedAudience(origin)
            .build();
    JwtClaims claims = consumer.processToClaims(token);
    assertThat(claims.getSubject()).isEqualTo("mailto:ops@farmlink.test");
    assertThat(claims.getAudience()).containsExactly(origin);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "429 | 120 | 120",
        "503 | 7 | 7",
        "429 | Tue, 01 Apr 2031 00:02:00 GMT | 120",
        "429 | Mon, 31 Mar 2031 23:00:00 GMT | 0",
        "429 | 86400 | 3600",
        "429 | 99999999999999999999 | 60",
        "429 | -5 | 60",
        "429 | soon | 60",
        "429 | | 60",
        "503 | soon | ",
        "503 | | "
      })
  @DisplayName("[NOT-04] WebPushChannel은 Retry-After를 초와 날짜로 읽고 1시간까지만 따르며 429에 없으면 60초로 둔다")
  void readsRetryAfter(int status, String header, Long expectedSeconds) throws Exception {
    String endpoint =
        start(exchange -> {
          if (header != null) {
            exchange.getResponseHeaders().add("Retry-After", header);
          }
          respond(exchange, status);
        });

    PushResult result = channel().send(target(endpoint), MESSAGE);

    assertThat(result.outcome()).isEqualTo(PushResult.Outcome.RETRY);
    assertThat(result.retryAfter())
        .isEqualTo(expectedSeconds == null ? null : Duration.ofSeconds(expectedSeconds));
  }

  private WebPushChannel channel() {
    return channel(VapidKeys.generate());
  }

  private WebPushChannel channel(VapidKeys.Keys vapid) {
    PushProperties properties =
        new PushProperties(
            List.of("fcm.googleapis.com"),
            vapid.publicKey(),
            9,
            vapid.privateKey(),
            "mailto:ops@farmlink.test",
            List.of(1, 5, 30, 120),
            1);
    return new WebPushChannel(properties, CLOCK);
  }

  private static PushTarget target(String endpoint) {
    return new PushTarget(endpoint, VapidKeys.generate().publicKey(), VapidKeys.auth());
  }

  private static byte[] decrypt(byte[] payload, VapidKeys.Keys subscription, String auth)
      throws Exception {
    byte[] salt = Arrays.copyOfRange(payload, 0, 16);
    int keyIdLength = payload[20] & 0xFF;
    byte[] serverPublicKey = Arrays.copyOfRange(payload, 21, 21 + keyIdLength);
    byte[] ciphertext = Arrays.copyOfRange(payload, 21 + keyIdLength, payload.length);
    byte[] clientPublicKey = Base64.getUrlDecoder().decode(subscription.publicKey());
    byte[] authSecret = Base64.getUrlDecoder().decode(auth);
    PrivateKey privateKey = Utils.loadPrivateKey(subscription.privateKey());
    PublicKey publicKey = Utils.loadPublicKey(serverPublicKey);
    KeyAgreement agreement = KeyAgreement.getInstance("ECDH", BouncyCastleProvider.PROVIDER_NAME);
    agreement.init(privateKey);
    agreement.doPhase(publicKey, true);
    byte[] sharedSecret = agreement.generateSecret();
    byte[] info =
        concat(
            "WebPush: info\0".getBytes(StandardCharsets.UTF_8), clientPublicKey, serverPublicKey);
    byte[] secret = hkdf(sharedSecret, authSecret, info, 32);
    byte[] key =
        hkdf(secret, salt, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.UTF_8), 16);
    byte[] nonce =
        hkdf(secret, salt, "Content-Encoding: nonce\0".getBytes(StandardCharsets.UTF_8), 12);
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding", BouncyCastleProvider.PROVIDER_NAME);
    cipher.init(
        Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
    byte[] plaintext = cipher.doFinal(ciphertext);
    return Arrays.copyOfRange(plaintext, 0, plaintext.length - 1);
  }

  private static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) {
    HKDFBytesGenerator generator = new HKDFBytesGenerator(new SHA256Digest());
    generator.init(new HKDFParameters(ikm, salt, info));
    byte[] result = new byte[length];
    generator.generateBytes(result, 0, length);
    return result;
  }

  private static byte[] concat(byte[]... parts) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      out.writeBytes(part);
    }
    return out.toByteArray();
  }

  private String start(HttpHandler handler) throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", handler);
    server.start();
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/push";
  }

  private static void respond(HttpExchange exchange, int status) throws IOException {
    exchange.sendResponseHeaders(status, -1);
    exchange.close();
  }
}
