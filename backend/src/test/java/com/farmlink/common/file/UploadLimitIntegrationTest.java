package com.farmlink.common.file;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.ProbeSecurityConfig;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * MockMvc는 multipart 크기 한도(Tomcat 파서)를 거치지 않으므로 실제 서버 포트로 요청한다. 그래야 설정값(max-file-size,
 * max-request-size, max-swallow-size) 회귀가 잡힌다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({UploadLimitIntegrationTest.Probe.class, ProbeSecurityConfig.class})
class UploadLimitIntegrationTest extends IntegrationTestBase {

  static final String URL = "/__test-only__/upload";
  static final long MB = 1024L * 1024L;

  @TempDir static Path uploadDir;

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("farmlink.upload-dir", uploadDir::toString);
  }

  @LocalServerPort int port;
  @Autowired MultipartProperties multipart;

  @TestComponent
  @RestController
  static class Probe {
    @PostMapping(URL)
    String upload(@RequestParam("file") MultipartFile file) {
      return "ok";
    }
  }

  private HttpResponse<String> post(int... partSizes) throws Exception {
    String boundary = "----b" + System.nanoTime();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (int i = 0; i < partSizes.length; i++) {
      out.write(
          ("--"
                  + boundary
                  + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a"
                  + i
                  + ".png\"\r\nContent-Type: image/png\r\n\r\n")
              .getBytes(StandardCharsets.UTF_8));
      out.write(new byte[partSizes[i]]);
      out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }
    out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    HttpRequest req =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + URL))
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()))
            .build();
    return HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
  }

  @Test
  @DisplayName("파일당 한도(5MB, PRD 6절)와 같은 크기 파일은 413이 아니다")
  void fileAtLimit() throws Exception {
    assertThat(post((int) (5 * MB)).statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("파일당 한도(5MB, PRD 6절)보다 1바이트 큰 파일은 413 PAYLOAD_TOO_LARGE JSON이다")
  void fileOverLimit() throws Exception {
    HttpResponse<String> res = post((int) (5 * MB) + 1);

    assertThat(res.statusCode()).isEqualTo(413);
    assertThat(res.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
    assertThat(res.body()).contains("\"code\":\"PAYLOAD_TOO_LARGE\"");
  }

  @Test
  @DisplayName("파일은 한도 이하여도 요청 전체가 10MB(ARCHITECTURE 설정값)를 넘으면 413 PAYLOAD_TOO_LARGE JSON이다")
  void requestOverLimit() throws Exception {
    int part = (int) (3.5 * MB);

    HttpResponse<String> res = post(part, part, part);

    assertThat(res.statusCode()).isEqualTo(413);
    assertThat(res.body()).contains("\"code\":\"PAYLOAD_TOO_LARGE\"");
  }

  @Test
  @DisplayName("413 message의 숫자는 설정 객체의 값에서 만든 것이다")
  void messageFromSettings() throws Exception {
    HttpResponse<String> res = post((int) (5 * MB) + 1);

    String file = DataSizeFormatter.format(multipart.getMaxFileSize().toBytes());
    String request = DataSizeFormatter.format(multipart.getMaxRequestSize().toBytes());
    assertThat(file).isEqualTo("5MB");
    assertThat(request).isEqualTo("10MB");
    assertThat(res.body()).contains(file).contains(request);
  }

  @Test
  @DisplayName("파일당 한도 초과와 요청 전체 한도 초과는 두 한도를 모두 적은 같은 message다")
  void sameMessageForBothLimits() throws Exception {
    int part = (int) (3.5 * MB);
    String message = "\"message\":\"요청이 너무 큽니다. 파일은 5MB 이하, 요청 전체는 10MB 이하여야 합니다.\"";

    HttpResponse<String> fileOver = post((int) (5 * MB) + 1);
    HttpResponse<String> requestOver = post(part, part, part);

    assertThat(fileOver.statusCode()).isEqualTo(413);
    assertThat(fileOver.body()).contains(message);
    assertThat(requestOver.statusCode()).isEqualTo(413);
    assertThat(requestOver.body()).contains(message);
  }
}
