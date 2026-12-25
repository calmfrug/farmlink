package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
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
class AdminMemberWithdrawApiTest extends IntegrationTestBase {

  private static final String REASON = "허위 정보로 가입한 사실이 확인됨";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String TOO_SHORT = "사유는 2~500자로 입력하세요.";
  private static final LocalDateTime FINISHED_AT = LocalDateTime.of(2031, 4, 1, 18, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  private final JsonMapper json = JsonMapper.builder().build();
  private MockHttpSession admin;
  private long adminId;
  private long userId;
  private long otherId;

  @BeforeEach
  void setUp() throws Exception {
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[MEM-06] 진행 중 건이 없는 ACTIVE USER를 사유와 함께 탈퇴 처리하면 200 WITHDRAWN이고 MEM-04 값으로 비식별된다")
  void withdrawsAndAnonymizes() throws Exception {
    String passwordHash = column(userId, "password");

    act(userId, body(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value((int) userId))
        .andExpect(jsonPath("$.status").value("WITHDRAWN"))
        .andExpect(jsonPath("$.email").value("wi***@deleted.local"))
        .andExpect(jsonPath("$.name").value("탈퇴회원"))
        .andExpect(jsonPath("$.withdrawnAt").isNotEmpty());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT email, name, phone, status, withdrawn_at, password FROM member WHERE id = ?",
            userId);
    assertThat(row.get("email")).isEqualTo("withdrawn_" + userId + "@deleted.local");
    assertThat(row.get("name")).isEqualTo("탈퇴회원");
    assertThat(row.get("phone")).isNull();
    assertThat(row.get("status")).isEqualTo("WITHDRAWN");
    assertThat(row.get("withdrawn_at")).isNotNull();
    assertThat(row.get("password")).isEqualTo(passwordHash);
  }

  @Test
  @DisplayName("[MEM-06] SUSPENDED USER를 탈퇴 처리하면 200 WITHDRAWN이다")
  void withdrawsSuspended() throws Exception {
    long suspended = MemberFixture.insert(jdbc, passwordEncoder, "s@farm.com", "USER", "SUSPENDED");

    act(suspended, body(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("WITHDRAWN"));

    assertThat(column(suspended, "status")).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName("[MEM-06] (E-15) 대상이 작업자로 낸 APPLIED 지원은 탈퇴 처리하면 CANCELED(SYSTEM)이다")
  void cancelsAppliedApplications() throws Exception {
    long jobId = JobFixture.insert(jdbc, otherId, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, userId, "APPLIED");

    act(userId, body(REASON)).andExpect(status().isOk());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT status, canceled_by, canceled_at FROM job_application WHERE id = ?",
            applicationId);
    assertThat(row.get("status")).isEqualTo("CANCELED");
    assertThat(row.get("canceled_by")).isEqualTo("SYSTEM");
    assertThat(row.get("canceled_at")).isNotNull();
  }

  @Test
  @DisplayName("[MEM-06] ADMIN 회원을 탈퇴 처리하면 409 INVALID_STATE이고 상태와 이력이 그대로다")
  void adminCannotBeWithdrawn() throws Exception {
    long otherAdmin =
        MemberFixture.insert(jdbc, passwordEncoder, "admin2@farm.com", "ADMIN", "ACTIVE");

    act(otherAdmin, body(REASON))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(column(otherAdmin, "status")).isEqualTo("ACTIVE");
    assertThat(historyCount(otherAdmin)).isZero();
  }

  @Test
  @DisplayName("[MEM-06] 이미 WITHDRAWN인 회원을 탈퇴 처리하면 409 INVALID_STATE이고 이력이 남지 않는다")
  void alreadyWithdrawn() throws Exception {
    long withdrawn = MemberFixture.insert(jdbc, passwordEncoder, "w@farm.com", "USER", "WITHDRAWN");

    act(withdrawn, body(REASON))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(historyCount(withdrawn)).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"OPEN", "ACCEPTED", "UNPAID"})
  @DisplayName(
      "[MEM-06] 대상의 OPEN 공고, ACCEPTED 지원, 구인자로 지급하지 않은 UNPAID 정산이 있으면 409 WITHDRAW_BLOCKED이고 이력이 남지 않는다")
  void blocked(String blocker) throws Exception {
    switch (blocker) {
      case "OPEN" -> JobFixture.insert(jdbc, userId, "OPEN");
      case "ACCEPTED" ->
          ApplicationFixture.insert(
              jdbc, JobFixture.insert(jdbc, otherId, "COMPLETED"), userId, "ACCEPTED");
      default -> {
        long jobId = JobFixture.insert(jdbc, userId, "COMPLETED");
        long applicationId =
            ApplicationFixture.insertFinished(jdbc, jobId, otherId, "COMPLETED", FINISHED_AT);
        SettlementFixture.insert(jdbc, applicationId, userId, otherId, 120000, 1, "UNPAID");
      }
    }

    act(userId, body(REASON))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("WITHDRAW_BLOCKED"));

    assertThat(column(userId, "status")).isEqualTo("ACTIVE");
    assertThat(column(userId, "email")).isEqualTo("user@farm.com");
    assertThat(historyCount(userId)).isZero();
  }

  @Test
  @DisplayName("[MEM-06] 대상이 작업자로 받을 UNPAID 정산이 있어도 탈퇴 처리하면 200 WITHDRAWN이고 정산은 UNPAID로 남는다")
  void unpaidAsWorkerDoesNotBlock() throws Exception {
    long jobId = JobFixture.insert(jdbc, otherId, "COMPLETED");
    long applicationId =
        ApplicationFixture.insertFinished(jdbc, jobId, userId, "COMPLETED", FINISHED_AT);
    long settlementId =
        SettlementFixture.insert(jdbc, applicationId, otherId, userId, 120000, 1, "UNPAID");

    act(userId, body(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("WITHDRAWN"));

    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM settlement WHERE id = ?", String.class, settlementId))
        .isEqualTo("UNPAID");
  }

  @Test
  @DisplayName("[MEM-06] 없는 회원 id를 탈퇴 처리하면 404 NOT_FOUND다")
  void unknownMember() throws Exception {
    act(999_999L, body(REASON))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[MEM-06] 로그인한 USER가 탈퇴 처리를 호출하면 403 FORBIDDEN이고 상태가 그대로다")
  void userIsForbidden() throws Exception {
    mockMvc
        .perform(
            withToken(post("/api/admin/members/" + otherId + "/withdraw"))
                .session(login("user@farm.com"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(REASON)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(column(otherId, "status")).isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("[MEM-08] 탈퇴 처리에 성공하면 member_history에 admin_id, WITHDRAW, reason, created_at이 남는다")
  void recordsHistory() throws Exception {
    act(userId, body(REASON)).andExpect(status().isOk());

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT admin_id, action, reason, created_at FROM member_history WHERE member_id = ?",
            userId);
    assertThat(rows)
        .singleElement()
        .satisfies(row -> {
          assertThat(((Number) row.get("admin_id")).longValue()).isEqualTo(adminId);
          assertThat(row.get("action")).isEqualTo("WITHDRAW");
          assertThat(row.get("reason")).isEqualTo(REASON);
          assertThat(row.get("created_at")).isNotNull();
        });
  }

  @Test
  @DisplayName("[MEM-08] 사유가 없거나 1자인 탈퇴 처리는 400 INVALID_INPUT(reason)이고 상태가 그대로다")
  void reasonRequired() throws Exception {
    act(userId, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
    act(userId, body("가"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(TOO_SHORT)));

    assertThat(column(userId, "status")).isEqualTo("ACTIVE");
    assertThat(historyCount(userId)).isZero();
  }

  @Test
  @DisplayName(
      "[MEM-08] ACTIVE 회원의 탈퇴 처리 changes는 status before ACTIVE·after WITHDRAWN뿐이고 개인정보 값이 없다")
  void changesHaveOnlyStatus() throws Exception {
    act(userId, body(REASON)).andExpect(status().isOk());

    List<String> raws =
        jdbc.queryForList(
            "SELECT changes FROM member_history WHERE member_id = ? AND action = 'WITHDRAW'",
            String.class,
            userId);
    assertThat(raws).hasSize(1);
    String raw = raws.get(0);
    JsonNode changes = json.readTree(raw);
    assertThat(changes.propertyNames()).containsExactly("status");
    assertThat(changes.get("status").get("before").asString()).isEqualTo("ACTIVE");
    assertThat(changes.get("status").get("after").asString()).isEqualTo("WITHDRAWN");
    assertThat(raw)
        .doesNotContain("user@farm.com", "김농부", "010-1234-5678", "password", "email", "phone");
  }

  private ResultActions act(long id, String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members/" + id + "/withdraw"))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String body(String reason) {
    return "{\"reason\":\"" + reason + "\"}";
  }

  private String column(long id, String name) {
    return jdbc.queryForObject("SELECT " + name + " FROM member WHERE id = ?", String.class, id);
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
