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
import org.springframework.boot.test.web.server.LocalServerPort;

/** multipart 한도는 실제 서블릿 컨테이너가 검사하므로 MockMvc 대신 임의 포트 서버로 검증한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PayloadTooLargeAdviceTest extends IntegrationTestBase {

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
    assertThat(response.body()).contains("\"fieldErrors\":[]");
  }

  @Test
  @DisplayName("5MB 이하 업로드는 통과한다")
  void uploadWithinLimitIsAccepted() throws Exception {
    HttpResponse<String> response = upload(1024);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo("1024");
  }
}
