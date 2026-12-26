package com.farmlink.common.code;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CommonCodeContentLengthTest extends IntegrationTestBase {

  @LocalServerPort int port;

  @Test
  @DisplayName("공통코드 응답은 Content-Length가 본문 크기와 같고 10분 보관 헤더가 있다")
  void hasContentLength() throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/codes/REPORT_REASON"))
            .build();

    HttpResponse<byte[]> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofByteArray());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Length"))
        .hasValue(String.valueOf(response.body().length));
    assertThat(response.headers().firstValue("Cache-Control")).hasValue("max-age=600, private");
  }
}
