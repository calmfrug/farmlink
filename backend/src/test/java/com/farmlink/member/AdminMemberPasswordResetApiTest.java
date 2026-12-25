package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ExcelReader;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AdminMemberPasswordResetApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String NOW_JSON = "2031-04-01T12:00:00+09:00";
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final String REASON = "요청을 확인했으나 본인 확인이 되지 않아 무시함";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private MockHttpSession admin;
  private long adminId;
  private long requested;
  private long plain;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    requested = MemberFixture.insert(jdbc, passwordEncoder, "req@farm.com", "USER", "ACTIVE");
    plain = MemberFixture.insert(jdbc, passwordEncoder, "plain@farm.com", "USER", "ACTIVE");
    jdbc.update(
        "UPDATE member SET password_reset_requested_at = ? WHERE id = ?", NOW_KST, requested);
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[MEM-12] 관리자가 resetRequested=true로 조회하면 요청한 회원만 오고 passwordResetRequestedAt이 요청 시각이다")
  void listResetRequestedTrue() throws Exception {
    mockMvc
        .perform(get("/api/admin/members?resetRequested=true").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].id").value(requested))
        .andExpect(jsonPath("$.content[0].passwordResetRequestedAt").value(NOW_JSON));
  }

  @Test
  @DisplayName(
      "[MEM-12] resetRequested=false면 요청하지 않은 회원만 오고 passwordResetRequestedAt은 null이다. 파라미터가 없으면 둘 다 있다")
  void listResetRequestedFalse() throws Exception {
    mockMvc
        .perform(get("/api/admin/members?resetRequested=false&memberType=USER").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].id").value(plain))
        .andExpect(jsonPath("$.content[0].passwordResetRequestedAt").value(nullValue()));
    mockMvc
        .perform(get("/api/admin/members?memberType=USER").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(2)));
  }

  @Test
  @DisplayName("[MEM-12] 관리자가 회원 상세를 조회하면 passwordResetRequestedAt이 요청 시각이다")
  void detailShowsRequestedAt() throws Exception {
    mockMvc
        .perform(sameOrigin(get("/api/admin/members/" + requested)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.passwordResetRequestedAt").value(NOW_JSON));
  }

  @Test
  @DisplayName("[MEM-12] 요청한 회원이 있을 때 엑셀을 resetRequested=true로 받으면 그 회원 행만 내려온다")
  void excelFollowsResetRequested() throws Exception {
    byte[] xlsx =
        mockMvc
            .perform(sameOrigin(get("/api/admin/members/excel?resetRequested=true")).session(admin))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    List<List<String>> rows = ExcelReader.rows(xlsx);
    assertThat(rows).hasSize(2);
    assertThat(rows.get(1).get(0)).isEqualTo(String.valueOf(requested));
  }

  @Test
  @DisplayName("[MEM-12] 관리자가 요청 무시에 reason을 보내면 204이고 password_reset_requested_at이 NULL이다")
  void dismissClearsRequest() throws Exception {
    dismiss(requested, body(REASON)).andExpect(status().isNoContent());

    assertThat(requestedAt(requested)).isNull();
  }

  @Test
  @DisplayName(
      "[MEM-08] 무시한 뒤 변경 이력을 조회하면 action RESET_DISMISS, reason, adminId가 있고 changes는 null이다")
  void dismissRecordsHistory() throws Exception {
    dismiss(requested, body(REASON)).andExpect(status().isNoContent());

    mockMvc
        .perform(get("/api/admin/members/" + requested + "/history").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].action").value("RESET_DISMISS"))
        .andExpect(jsonPath("$.content[0].reason").value(REASON))
        .andExpect(jsonPath("$.content[0].adminId").value(adminId))
        .andExpect(jsonPath("$.content[0].changes").value(nullValue()));
  }

  @Test
  @DisplayName("[MEM-12] 요청이 없는 USER에게 무시를 호출하면 409 INVALID_STATE이고 이력이 늘지 않는다")
  void dismissWithoutRequest() throws Exception {
    dismiss(plain, body(REASON))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(historyCount(plain)).isZero();
  }

  @Test
  @DisplayName("[MEM-12] 무시한 회원에게 같은 무시를 한 번 더 호출하면 409 INVALID_STATE다")
  void dismissTwice() throws Exception {
    dismiss(requested, body(REASON)).andExpect(status().isNoContent());

    dismiss(requested, body(REASON))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    assertThat(historyCount(requested)).isEqualTo(1);
  }

  @Test
  @DisplayName("[MEM-12] ADMIN 회원이나 탈퇴 회원에게 무시를 호출하면 409 INVALID_STATE다")
  void dismissAdminOrWithdrawn() throws Exception {
    long otherAdmin =
        MemberFixture.insert(jdbc, passwordEncoder, "admin2@farm.com", "ADMIN", "ACTIVE");
    long withdrawn = MemberFixture.insert(jdbc, passwordEncoder, "w@farm.com", "USER", "WITHDRAWN");

    for (long id : List.of(otherAdmin, withdrawn)) {
      dismiss(id, body(REASON))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }
  }

  @Test
  @DisplayName("[MEM-12] reason이 없거나 공백만 있으면 400 INVALID_INPUT, field reason 하나이고 요청 시각이 그대로다")
  void dismissRequiresReason() throws Exception {
    for (String body : List.of("{}", body("   "))) {
      dismiss(requested, body)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
          .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
    }

    assertThat(requestedAt(requested)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[MEM-12] 없는 회원 id로 무시를 호출하면 404 NOT_FOUND다")
  void dismissUnknownMember() throws Exception {
    dismiss(999_999L, body(REASON))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[MEM-12] USER로 로그인해 무시를 호출하면 403 FORBIDDEN이고 요청 시각이 그대로다")
  void dismissForbiddenForUser() throws Exception {
    MockHttpSession user = login("plain@farm.com");

    mockMvc
        .perform(
            withToken(delete(url(requested)))
                .session(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(REASON)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(requestedAt(requested)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[MEM-12] USER로 로그인해 resetRequested=true로 목록을 조회하면 403 FORBIDDEN이다")
  void listForbiddenForUser() throws Exception {
    MockHttpSession user = login("plain@farm.com");

    mockMvc
        .perform(get("/api/admin/members?resetRequested=true").session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[MEM-12] 비로그인이 무시를 호출하면 401 UNAUTHORIZED이고 CSRF 토큰이 없으면 403 CSRF_INVALID다")
  void dismissAnonymous() throws Exception {
    mockMvc
        .perform(
            withToken(delete(url(requested)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(REASON)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    mockMvc
        .perform(
            delete(url(requested)).contentType(MediaType.APPLICATION_JSON).content(body(REASON)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

    assertThat(requestedAt(requested)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName(
      "[MEM-12] 요청한 회원에게 임시 비밀번호를 발급하면 password_reset_requested_at이 NULL이고 목록 resetRequested=true에 없다")
  void resetPasswordClearsRequest() throws Exception {
    reset(requested).andExpect(status().isOk());

    assertThat(requestedAt(requested)).isNull();
    mockMvc
        .perform(get("/api/admin/members?resetRequested=true").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(0)));
  }

  @Test
  @DisplayName("[MEM-11] 요청이 없는 회원에게 임시 비밀번호를 발급하면 200이고 요청 시각은 NULL 그대로다")
  void resetPasswordWithoutRequest() throws Exception {
    reset(plain).andExpect(status().isOk());

    assertThat(requestedAt(plain)).isNull();
  }

  @Test
  @DisplayName("[MEM-12] 요청한 회원을 관리자가 탈퇴 처리하면 password_reset_requested_at이 NULL이다")
  void adminWithdrawClearsRequest() throws Exception {
    mockMvc
        .perform(
            withToken(post("/api/admin/members/" + requested + "/withdraw"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(REASON)))
        .andExpect(status().isOk());

    assertThat(requestedAt(requested)).isNull();
  }

  @Test
  @DisplayName("[MEM-12] 요청한 회원이 본인 탈퇴하면 password_reset_requested_at이 NULL이다")
  void selfWithdrawClearsRequest() throws Exception {
    MockHttpSession user = login("req@farm.com");

    mockMvc
        .perform(
            withToken(delete("/api/members/me"))
                .session(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\"}".formatted(PASSWORD)))
        .andExpect(status().isNoContent());

    assertThat(requestedAt(requested)).isNull();
  }

  @Test
  @DisplayName("[MEM-12] 요청한 회원을 관리자가 정지한 뒤 해제하면 요청 시각이 그대로다")
  void suspendResumeKeepsRequest() throws Exception {
    for (String action : List.of("suspend", "resume")) {
      mockMvc
          .perform(
              withToken(post("/api/admin/members/" + requested + "/" + action))
                  .session(admin)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(body(REASON)))
          .andExpect(status().isOk());
    }

    assertThat(requestedAt(requested)).isEqualTo(NOW_KST);
  }

  private static String url(long id) {
    return "/api/admin/members/" + id + "/password-reset-request";
  }

  private ResultActions dismiss(long id, String body) throws Exception {
    return mockMvc.perform(
        withToken(delete(url(id)))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions reset(long id) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members/" + id + "/reset-password"))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body(REASON)));
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }

  private static String body(String reason) {
    return "{\"reason\":\"" + reason + "\"}";
  }

  private LocalDateTime requestedAt(long id) {
    return jdbc.queryForObject(
        "SELECT password_reset_requested_at FROM member WHERE id = ?", LocalDateTime.class, id);
  }

  private int historyCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM member_history WHERE member_id = ?", Integer.class, memberId);
  }
}
