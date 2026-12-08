package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/** MockMvc는 JSESSIONID Set-Cookie를 쓰지 않아 실제 Tomcat으로 본다. 트랜잭션 밖이라 만든 회원을 직접 지운다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LoginSessionCookieTest extends IntegrationTestBase {

  private static final String EMAIL = "cookie@farm.com";

  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member WHERE email = ?", EMAIL);
  }

  @Test
  @DisplayName("[MEM-02] ACTIVE USER가 로그인하면 200이고 JSESSIONID 쿠키가 온다")
  void loginIssuesSessionCookie() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    String base = "http://localhost:" + port;
    HttpClient client = HttpClient.newHttpClient();

    HttpResponse<String> csrf =
        client.send(
            HttpRequest.newBuilder(URI.create(base + "/api/auth/csrf")).build(),
            HttpResponse.BodyHandlers.ofString());
    String xsrf =
        csrf.headers().allValues("Set-Cookie").stream()
            .filter(c -> c.startsWith("XSRF-TOKEN="))
            .map(c -> c.substring("XSRF-TOKEN=".length(), c.indexOf(';')))
            .findFirst()
            .orElseThrow();
    String token =
        tools.jackson.databind.json.JsonMapper.shared()
            .readTree(csrf.body())
            .get("token")
            .asString();

    HttpResponse<String> login =
        client.send(
            HttpRequest.newBuilder(URI.create(base + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .header("Cookie", "XSRF-TOKEN=" + xsrf)
                .header("X-XSRF-TOKEN", token)
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD)))
                .build(),
            HttpResponse.BodyHandlers.ofString());

    assertThat(login.statusCode()).isEqualTo(200);
    assertThat(login.headers().allValues("Set-Cookie"))
        .anyMatch(c -> c.startsWith("JSESSIONID=") && c.contains("HttpOnly"));
  }
}
