package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class JobFileUploadLimitTest extends IntegrationTestBase {

  private static final String EMAIL = "limit-poster@farm.com";
  private static final int FILE_LIMIT = 5 * 1024 * 1024;
  private static final byte[] PNG_SIGNATURE = {
    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
  };

  @TempDir static Path uploadDir;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry registry) {
    registry.add("farmlink.upload-dir", uploadDir::toString);
  }

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private final CookieManager cookies = new CookieManager();
  private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();
  private long jobId;

  @BeforeEach
  void setUp() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, EMAIL, "USER", "ACTIVE");
    jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now().plusDays(10)));
    send(HttpRequest.newBuilder(uri("/api/auth/csrf")).GET());
    HttpResponse<String> login =
        send(
            HttpRequest.newBuilder(uri("/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD))));
    assertThat(login.statusCode()).isEqualTo(200);
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_post_file");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email = ?", EMAIL);
  }

  @Test
  @DisplayName("[JOB-02] 파일당 한도를 1바이트 넘는 파일을 올리면 413 PAYLOAD_TOO_LARGE다")
  void fileOverLimitIsPayloadTooLarge() throws Exception {
    HttpResponse<String> res = upload(FILE_LIMIT + 1);

    assertThat(res.statusCode()).isEqualTo(413);
    assertThat(res.body()).contains("\"code\":\"PAYLOAD_TOO_LARGE\"");
  }

  @Test
  @DisplayName("[JOB-02] 파일당 한도와 같은 크기의 사진은 201이다")
  void fileAtLimitIsCreated() throws Exception {
    HttpResponse<String> res = upload(FILE_LIMIT);

    assertThat(res.statusCode()).isEqualTo(201);
  }

  @Test
  @DisplayName("[JOB-02] 토큰 헤더 없이 올리면 본문을 풀지 않아 한도를 넘는 파일도 413이 아니라 403 CSRF_INVALID다")
  void uploadWithoutTokenIsRejectedBeforeParsing() throws Exception {
    HttpResponse<String> res =
        client.send(uploadRequest(FILE_LIMIT + 1).build(), HttpResponse.BodyHandlers.ofString());

    assertThat(res.statusCode()).isEqualTo(403);
    assertThat(res.body()).contains("\"code\":\"CSRF_INVALID\"");
  }

  @Test
  @DisplayName("[JOB-02] 업로드 주소에 토큰 없이 폼 형식으로 보내면 본문을 읽지 않고 403이다")
  void formBodyIsRejectedBeforeReading() throws Exception {
    try (Socket socket = new Socket("localhost", port)) {
      socket.setSoTimeout(5_000);
      String headersOnly =
          "PATCH /api/jobs/%d/files HTTP/1.1\r\n".formatted(jobId)
              + "Host: localhost\r\n"
              + "Content-Type: application/x-www-form-urlencoded\r\n"
              + "Content-Length: 1000\r\n\r\n";
      socket.getOutputStream().write(headersOnly.getBytes(StandardCharsets.US_ASCII));
      BufferedReader response =
          new BufferedReader(
              new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

      assertThatCode(() -> assertThat(response.readLine()).startsWith("HTTP/1.1 403"))
          .doesNotThrowAnyException();
    }
  }

  @Test
  @DisplayName("[JOB-02] 파일이 아닌 multipart 필드가 64KB를 넘으면 메모리에 올리지 않고 413 PAYLOAD_TOO_LARGE다")
  void largeFormFieldIsPayloadTooLarge() throws Exception {
    String body =
        "--b\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\n"
            + "a".repeat(64 * 1024 + 1)
            + "\r\n--b--\r\n";

    HttpResponse<String> res =
        send(
            HttpRequest.newBuilder(uri("/api/jobs/" + jobId + "/files"))
                .header("Content-Type", "multipart/form-data; boundary=b")
                .POST(HttpRequest.BodyPublishers.ofString(body)));

    assertThat(res.statusCode()).isEqualTo(413);
    assertThat(res.body()).contains("\"code\":\"PAYLOAD_TOO_LARGE\"");
  }

  private HttpResponse<String> upload(int size) throws Exception {
    return send(uploadRequest(size));
  }

  private HttpRequest.Builder uploadRequest(int size) throws Exception {
    String boundary = "----b" + System.nanoTime();
    byte[] content = new byte[size];
    System.arraycopy(PNG_SIGNATURE, 0, content, 0, PNG_SIGNATURE.length);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\""
                + "\r\nContent-Type: image/png\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    out.write(content);
    out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    return HttpRequest.newBuilder(uri("/api/jobs/" + jobId + "/files"))
        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
        .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()));
  }

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    String token =
        cookies.getCookieStore().getCookies().stream()
            .filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
            .map(HttpCookie::getValue)
            .findFirst()
            .orElse("");
    return client.send(
        request.header("X-XSRF-TOKEN", token).build(), HttpResponse.BodyHandlers.ofString());
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }
}
