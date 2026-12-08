package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** MockMvc에는 서블릿 컨테이너의 세션 쿠키 설정이 없어 실제 Tomcat을 띄워 Set-Cookie를 본다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(SessionCookieTestBase.Probe.class)
abstract class SessionCookieTestBase extends IntegrationTestBase {

  @LocalServerPort int port;

  List<String> setCookies(String path) throws Exception {
    HttpResponse<String> response =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(200);
    return response.headers().allValues("Set-Cookie");
  }

  String sessionCookie() throws Exception {
    return setCookies("/api/codes/session").stream()
        .filter(c -> c.startsWith("JSESSIONID="))
        .findFirst()
        .orElseThrow();
  }

  String xsrfCookie() throws Exception {
    return setCookies("/api/auth/csrf").stream()
        .filter(c -> c.startsWith("XSRF-TOKEN="))
        .findFirst()
        .orElseThrow();
  }

  @TestComponent
  @RestController
  static class Probe {
    @GetMapping("/api/codes/session")
    String session(HttpSession session) {
      return session.getId();
    }
  }
}
