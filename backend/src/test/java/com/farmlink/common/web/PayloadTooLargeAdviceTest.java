package com.farmlink.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;

/** multipart 한도는 실제 서블릿 컨테이너가 검사하므로 MockMvc 대신 임의 포트 서버로 검증한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PayloadTooLargeAdviceTest.UploadProbe.class)
class PayloadTooLargeAdviceTest extends IntegrationTestBase {

  /**
   * 이 테스트에만 등록하는 업로드 엔드포인트다. 테스트 클래스의 중첩 클래스는 Spring Boot TestTypeExcludeFilter가 컴포넌트 스캔에서 빼므로 다른
   * 테스트 컨텍스트에 등록되지 않는다. 이 테스트에는 @Import로만 들어온다. 최상위 클래스로 옮기지 말 것. @TestComponent는 중첩 여부와 무관하게 스캔에서
   * 빠지도록 하는 안전장치다.
   */
  @TestComponent
  @Controller
  @ResponseBody
  static class UploadProbe {
    @PostMapping("/test/upload")
    long upload(@RequestParam("file") MultipartFile file) {
      return file.getSize();
    }
  }

  @LocalServerPort private int port;

  private HttpResponse<String> upload(int sizeBytes) throws Exception {
    String boundary = "----farmlink";
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.write(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.bin\""
                + "\r\nContent-Type: application/octet-stream\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    body.write(new byte[sizeBytes]);
    body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/test/upload"))
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
            .build();
    return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
  }

  @Test
  @DisplayName("파일당 5MB를 넘는 업로드는 413 PAYLOAD_TOO_LARGE JSON으로 거절한다")
  void oversizedUploadReturns413Json() throws Exception {
    HttpResponse<String> response = upload(6 * 1024 * 1024);

    assertThat(response.statusCode()).isEqualTo(413);
    assertThat(response.body()).contains("\"code\":\"PAYLOAD_TOO_LARGE\"");
    assertThat(response.body()).contains("파일당 5MB", "요청 전체는 10MB");
    assertThat(response.body()).contains("\"fieldErrors\":[]");
  }

  @Test
  @DisplayName("9MB 요청도 413 PAYLOAD_TOO_LARGE JSON으로 거절한다")
  // 직접 접속에서 server.tomcat.max-swallow-size를 기본값 2MB로 되돌리면 이 테스트가 실패한다(연결이 끊긴다).
  void largeOversizedUploadStillReturns413Json() throws Exception {
    HttpResponse<String> response = upload(9 * 1024 * 1024);

    assertThat(response.statusCode()).isEqualTo(413);
    assertThat(response.body()).contains("\"code\":\"PAYLOAD_TOO_LARGE\"");
  }

  @Test
  @DisplayName("5MB 이하 업로드는 통과한다")
  void uploadWithinLimitIsAccepted() throws Exception {
    HttpResponse<String> response = upload(1024);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo("1024");
  }
}
