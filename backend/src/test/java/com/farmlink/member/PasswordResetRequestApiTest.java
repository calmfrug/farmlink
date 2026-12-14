package com.farmlink.member;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PasswordResetRequestApiTest extends SpyBeansIntegrationTestBase {

  private static final String EMAIL_MESSAGE = "이메일 형식이 맞지 않습니다. name@example.com처럼 100자 이하로 입력하세요.";
  private static final String REQUIRED_MESSAGE = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String URL = "/api/auth/password-reset-request";
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void fixClock() {
    doReturn(NOW).when(clock).instant();
  }

  @Test
  @DisplayName(
      "[MEM-12] ACTIVE인 USER의 이메일로 비로그인이 요청하면 204이고 password_reset_requested_at이 Clock 시각이다")
  void activeUserIsMarked() throws Exception {
    long id = member("user@farm.com", "USER", "ACTIVE");

    request("user@farm.com").andExpect(status().isNoContent());

    assertThat(requestedAt(id)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[MEM-12] SUSPENDED인 USER의 이메일로 요청하면 204이고 password_reset_requested_at이 Clock 시각이다")
  void suspendedUserIsMarked() throws Exception {
    long id = member("user@farm.com", "USER", "SUSPENDED");

    request("user@farm.com").andExpect(status().isNoContent());

    assertThat(requestedAt(id)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[MEM-12] 이미 요청 시각이 있는 회원이 시계를 늦춰 다시 요청하면 204이고 새 시각으로 덮어쓴다")
  void requestAgainOverwrites() throws Exception {
    long id = member("user@farm.com", "USER", "ACTIVE");
    request("user@farm.com").andExpect(status().isNoContent());
    doReturn(NOW.plusSeconds(3600)).when(clock).instant();

    request("user@farm.com").andExpect(status().isNoContent());

    assertThat(requestedAt(id)).isEqualTo(NOW_KST.plusHours(1));
  }

  @Test
  @DisplayName("[MEM-12] 대문자와 앞뒤 공백이 섞인 이메일로 요청하면 정규화해 그 회원의 시각이 채워진다")
  void emailIsNormalized() throws Exception {
    long id = member("user@farm.com", "USER", "ACTIVE");

    request("  User@Farm.COM ").andExpect(status().isNoContent());

    assertThat(requestedAt(id)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[MEM-12] 가입하지 않은 이메일로 요청하면 204이고 어떤 회원 행도 바뀌지 않는다")
  void unknownEmailChangesNothing() throws Exception {
    member("user@farm.com", "USER", "ACTIVE");
    List<Map<String, Object>> before = rows();

    request("nobody@farm.com").andExpect(status().isNoContent());

    assertThat(rows()).isEqualTo(before);
    assertThat(rows()).isNotEmpty();
    assertThat(requestedCount()).isZero();
  }

  @Test
  @DisplayName("[MEM-12] ADMIN 회원의 이메일로 요청하면 204이고 그 행의 password_reset_requested_at은 NULL 그대로다")
  void adminIsNotMarked() throws Exception {
    long id = member("admin@farm.com", "ADMIN", "ACTIVE");

    request("admin@farm.com").andExpect(status().isNoContent());

    assertThat(requestedAt(id)).isNull();
  }

  @Test
  @DisplayName("[MEM-12] 탈퇴한 회원의 원래 이메일로 요청하면 204이고 어떤 회원 행도 바뀌지 않는다")
  void withdrawnIsNotMarked() throws Exception {
    long id = member("user@farm.com", "USER", "WITHDRAWN");
    jdbc.update(
        "UPDATE member SET email = ? WHERE id = ?", "withdrawn_" + id + "@deleted.local", id);
    List<Map<String, Object>> before = rows();

    request("user@farm.com").andExpect(status().isNoContent());

    assertThat(rows()).isEqualTo(before);
    assertThat(requestedCount()).isZero();
  }

  @Test
  @DisplayName("[MEM-12] 가입한 이메일과 없는 이메일로 각각 요청하면 상태 코드와 본문이 같다(둘 다 204, 본문 없음)")
  void sameResponseForKnownAndUnknown() throws Exception {
    member("user@farm.com", "USER", "ACTIVE");

    request("user@farm.com").andExpect(status().isNoContent()).andExpect(content().string(""));
    request("nobody@farm.com").andExpect(status().isNoContent()).andExpect(content().string(""));
  }

  @Test
  @DisplayName("[MEM-12] 이메일이 형식에 맞지 않거나 100자를 넘거나 비어 있거나 없으면 400 INVALID_INPUT이고 field email 하나다")
  void invalidEmail() throws Exception {
    String tooLong = "a".repeat(92) + "@farm.com";
    for (Map.Entry<String, String> c :
        Map.of(
                "{\"email\":\"not-an-email\"}",
                EMAIL_MESSAGE,
                "{\"email\":\"%s\"}".formatted(tooLong),
                EMAIL_MESSAGE,
                "{\"email\":\"\"}",
                REQUIRED_MESSAGE,
                "{\"email\":\"   \"}",
                REQUIRED_MESSAGE,
                "{}",
                REQUIRED_MESSAGE)
            .entrySet()) {
      String body = c.getKey();
      mockMvc
          .perform(withToken(post(URL)).contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("email")))
          .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(c.getValue())));
    }
  }

  @Test
  @DisplayName("[MEM-12] 로그인하지 않았고 CSRF 토큰이 있으면 401이나 403이 아니라 204다")
  void anonymousIsAllowed() throws Exception {
    request("user@farm.com").andExpect(status().isNoContent());
  }

  @Test
  @DisplayName("[MEM-12] CSRF 토큰이 없으면 403 CSRF_INVALID이고 회원 행이 바뀌지 않는다")
  void csrfRequired() throws Exception {
    long id = member("user@farm.com", "USER", "ACTIVE");

    mockMvc
        .perform(
            post(URL)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"user@farm.com\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

    assertThat(requestedAt(id)).isNull();
  }

  private ResultActions request(String email) throws Exception {
    return mockMvc.perform(
        withToken(post(URL))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"%s\"}".formatted(email)));
  }

  private long member(String email, String type, String status) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, type, status);
  }

  private LocalDateTime requestedAt(long id) {
    return jdbc.queryForObject(
        "SELECT password_reset_requested_at FROM member WHERE id = ?", LocalDateTime.class, id);
  }

  private int requestedCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM member WHERE password_reset_requested_at IS NOT NULL", Integer.class);
  }

  private List<Map<String, Object>> rows() {
    return jdbc.queryForList("SELECT * FROM member ORDER BY id");
  }
}
