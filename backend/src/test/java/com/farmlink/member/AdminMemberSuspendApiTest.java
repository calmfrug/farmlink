package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ProtectedProbe;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Transactional
@Import(ProtectedProbe.class)
class AdminMemberSuspendApiTest extends IntegrationTestBase {

  private static final String REASON = "허위 정보로 가입한 사실이 확인됨";
  private static final String REQUIRED = "필수 항목이에요. 값을 입력하거나 골라 주세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  private final JsonMapper json = JsonMapper.builder().build();
  private MockHttpSession admin;
  private long adminId;
  private long userId;

  @BeforeEach
  void setUp() throws Exception {
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[MEM-06] ACTIVE USER를 reason과 함께 정지하면 200이고 status SUSPENDED다")
  void suspendsUser() throws Exception {
    act("suspend", userId, body(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value((int) userId))
        .andExpect(jsonPath("$.status").value("SUSPENDED"));

    assertThat(statusOf(userId)).isEqualTo("SUSPENDED");
  }

  @Test
  @DisplayName("[MEM-06] 정지된 회원이 올바른 비밀번호로 로그인하면 403 ACCOUNT_SUSPENDED다")
  void suspendedCannotLogin() throws Exception {
    act("suspend", userId, body(REASON)).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(post("/api/auth/login"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"user@farm.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
  }

  @Test
  @DisplayName("[MEM-06] 로그인해 둔 회원 세션은 정지 뒤 요청에서 401 UNAUTHORIZED다")
  void suspendedSessionIsRejected() throws Exception {
    MockHttpSession user = login("user@farm.com");
    mockMvc.perform(get(ProtectedProbe.PATH).session(user)).andExpect(status().isOk());

    act("suspend", userId, body(REASON)).andExpect(status().isOk());

    mockMvc
        .perform(get(ProtectedProbe.PATH).session(user))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[MEM-06] 정지된 회원을 해제하면 200이고 status ACTIVE이며 다시 로그인된다")
  void resumesUser() throws Exception {
    act("suspend", userId, body(REASON)).andExpect(status().isOk());

    act("resume", userId, body("확인 결과 오해로 밝혀짐"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"));

    assertThat(statusOf(userId)).isEqualTo("ACTIVE");
    login("user@farm.com");
  }

  @Test
  @DisplayName("[MEM-06] ADMIN 회원을 정지하면 409 INVALID_STATE이고 상태와 이력이 그대로다")
  void adminCannotBeSuspended() throws Exception {
    long otherAdmin =
        MemberFixture.insert(jdbc, passwordEncoder, "admin2@farm.com", "ADMIN", "ACTIVE");

    act("suspend", otherAdmin, body(REASON))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(statusOf(otherAdmin)).isEqualTo("ACTIVE");
    assertThat(historyCount(otherAdmin)).isZero();
  }

  @Test
  @DisplayName("[MEM-06] SUSPENDED 또는 WITHDRAWN 회원을 정지하면 409 INVALID_STATE다")
  void suspendRequiresActive() throws Exception {
    long suspended = MemberFixture.insert(jdbc, passwordEncoder, "s@farm.com", "USER", "SUSPENDED");
    long withdrawn = MemberFixture.insert(jdbc, passwordEncoder, "w@farm.com", "USER", "WITHDRAWN");

    for (long id : List.of(suspended, withdrawn)) {
      act("suspend", id, body(REASON))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("INVALID_STATE"));
      assertThat(historyCount(id)).isZero();
    }
    assertThat(statusOf(suspended)).isEqualTo("SUSPENDED");
    assertThat(statusOf(withdrawn)).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName("[MEM-06] ACTIVE 또는 WITHDRAWN 회원을 해제하면 409 INVALID_STATE다")
  void resumeRequiresSuspended() throws Exception {
    long withdrawn = MemberFixture.insert(jdbc, passwordEncoder, "w@farm.com", "USER", "WITHDRAWN");

    for (long id : List.of(userId, withdrawn)) {
      act("resume", id, body(REASON))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("INVALID_STATE"));
      assertThat(historyCount(id)).isZero();
    }
    assertThat(statusOf(userId)).isEqualTo("ACTIVE");
    assertThat(statusOf(withdrawn)).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName("[MEM-06] 없는 회원 id를 정지하거나 해제하면 404 NOT_FOUND다")
  void unknownMember() throws Exception {
    for (String action : List.of("suspend", "resume")) {
      act(action, 999_999L, body(REASON))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
  }

  @Test
  @DisplayName("[MEM-08] 정지와 해제는 SUSPEND, RESUME 이력에 admin_id, reason, status before·after가 남는다")
  void recordsHistory() throws Exception {
    act("suspend", userId, body(REASON)).andExpect(status().isOk());
    act("resume", userId, body("오해로 밝혀짐")).andExpect(status().isOk());

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT admin_id, action, reason, changes, created_at FROM member_history"
                + " WHERE member_id = ? ORDER BY id",
            userId);
    assertThat(rows).hasSize(2);
    assertThat(rows.get(0).get("action")).isEqualTo("SUSPEND");
    assertThat(rows.get(1).get("action")).isEqualTo("RESUME");
    assertThat(rows.get(0).get("reason")).isEqualTo(REASON);
    assertThat(rows.get(1).get("reason")).isEqualTo("오해로 밝혀짐");
    String[][] statuses = {{"ACTIVE", "SUSPENDED"}, {"SUSPENDED", "ACTIVE"}};
    for (int i = 0; i < 2; i++) {
      Map<String, Object> row = rows.get(i);
      assertThat(((Number) row.get("admin_id")).longValue()).isEqualTo(adminId);
      assertThat(row.get("created_at")).isNotNull();
      JsonNode changes = json.readTree(row.get("changes").toString());
      assertThat(changes.get("status").get("before").asString()).isEqualTo(statuses[i][0]);
      assertThat(changes.get("status").get("after").asString()).isEqualTo(statuses[i][1]);
      assertThat(changes.get("reason").asString()).isEqualTo((String) row.get("reason"));
      assertThat(row.get("changes").toString()).doesNotContain("password");
    }
  }

  @Test
  @DisplayName("[MEM-08] reason 없는 정지 또는 해제는 400 INVALID_INPUT이고 field reason이며 상태가 그대로다")
  void reasonRequired() throws Exception {
    for (String action : List.of("suspend", "resume")) {
      act(action, userId, "{}")
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
          .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
    }

    assertThat(statusOf(userId)).isEqualTo("ACTIVE");
    assertThat(historyCount(userId)).isZero();
  }

  @Test
  @DisplayName("[MEM-06] 로그인한 USER가 정지 또는 해제 API를 호출하면 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    MockHttpSession user = login("user@farm.com");

    for (String action : List.of("suspend", "resume")) {
      mockMvc
          .perform(
              withToken(post("/api/admin/members/" + userId + "/" + action))
                  .session(user)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(body(REASON)))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
    assertThat(statusOf(userId)).isEqualTo("ACTIVE");
  }

  private ResultActions act(String action, long id, String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members/" + id + "/" + action))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String body(String reason) {
    return "{\"reason\":\"" + reason + "\"}";
  }

  private String statusOf(long id) {
    return jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, id);
  }

  private int historyCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM member_history WHERE member_id = ?", Integer.class, memberId);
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
}
