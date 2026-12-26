package com.farmlink.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/** 매개변수는 Tomcat이 읽으므로 MockMvc로는 재현되지 않는다. HttpClient는 깨진 주소를 보내지 못해 소켓을 쓴다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class MalformedParameterTest extends IntegrationTestBase {

  @LocalServerPort int port;

  @Test
  @DisplayName("주소의 인코딩이 깨진 요청은 400 INVALID_INPUT이고 ERROR 로그가 없다")
  void brokenEncoding(CapturedOutput output) throws Exception {
    String response = get("/api/jobs?size=%zz");

    assertInvalidInput(response, output);
  }

  @Test
  @DisplayName("매개변수가 1,000개를 넘는 요청은 400 INVALID_INPUT이고 ERROR 로그가 없다")
  void tooManyParameters(CapturedOutput output) throws Exception {
    String query =
        IntStream.rangeClosed(1, 1001).mapToObj(i -> "a=1").collect(Collectors.joining("&"));

    String response = get("/api/jobs?" + query);

    assertInvalidInput(response, output);
  }

  private static void assertInvalidInput(String response, CapturedOutput output) {
    assertThat(response).startsWith("HTTP/1.1 400 ");
    assertThat(response).contains("\"code\":\"INVALID_INPUT\"").contains("\"fieldErrors\":[]");
    assertThat(output.getAll()).doesNotContain("InvalidParameterException");
  }

  private String get(String uri) throws IOException {
    try (Socket socket = new Socket("localhost", port)) {
      String request = "GET " + uri + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n";
      socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
      return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
