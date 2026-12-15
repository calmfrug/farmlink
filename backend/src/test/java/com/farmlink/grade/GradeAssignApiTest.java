package com.farmlink.grade;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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
class GradeAssignApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String REASON = "우수 활동 회원으로 지정합니다.";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String REASON_MESSAGE = "사유는 2~500자로 입력하세요.";
  private static final String LOCKED_UNTIL_MESSAGE = "만료일은 오늘 다음 날 이후로 고르세요.";
  private static final String DATE_RANGE_MESSAGE = "선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.";
  private static final String UNSELECTABLE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private LocalDate today;
  private long adminId;
  private long userId;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    userId = MemberFixture.insert(jdbc, passwordEncoder, "user@farm.com", "USER", "ACTIVE");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[GRD-03] SPROUT인 ACTIVE USER를 GOOD, 사유, 내일 lockedUntil로 지정하면 200 MemberAdminDetail이고 grade_history MANUAL 1행이 생긴다")
  void assignsGrade() throws Exception {
    LocalDate tomorrow = today.plusDays(1);

    assign(userId, body("GOOD", REASON, tomorrow))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(userId))
        .andExpect(jsonPath("$.gradeCode").value("GOOD"))
        .andExpect(jsonPath("$.gradeLockedUntil").value(tomorrow.toString()))
        .andExpect(jsonPath("$.activity").exists());

    List<Map<String, Object>> rows = gradeHistory(userId);
    assertThat(rows).hasSize(1);
    Map<String, Object> row = rows.get(0);
    assertThat(row.get("before_grade")).isEqualTo("SPROUT");
    assertThat(row.get("after_grade")).isEqualTo("GOOD");
    assertThat(row.get("change_type")).isEqualTo("MANUAL");
    assertThat(row.get("reason")).isEqualTo(REASON);
    assertThat(row.get("locked_until").toString()).isEqualTo(tomorrow.toString());
    assertThat(((Number) row.get("changed_by")).longValue()).isEqualTo(adminId);
  }

  @Test
  @DisplayName(
      "[GRD-03] Clock이 고정된 오늘에 lockedUntil이 오늘 또는 어제면 400 INVALID_INPUT(field lockedUntil)이고 member와 이력은 그대로다")
  void lockedUntilMustBeAfterToday() throws Exception {
    for (LocalDate lockedUntil : List.of(today, today.minusDays(1))) {
      assign(userId, body("GOOD", REASON, lockedUntil))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("lockedUntil")))
          .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(LOCKED_UNTIL_MESSAGE)));
    }
    assertUnchanged(userId);
  }

  @Test
  @DisplayName(
      "[GRD-03] lockedUntil이 MySQL DATE 범위(9999-12-31) 밖이면 400 INVALID_INPUT(field lockedUntil)이고 member와 이력은 그대로다")
  void lockedUntilWithinDateRange() throws Exception {
    assign(
            userId,
            "{\"gradeCode\":\"GOOD\",\"reason\":\"%s\",\"lockedUntil\":\"+10000-01-01\"}"
                .formatted(REASON))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("lockedUntil")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(DATE_RANGE_MESSAGE)));

    assertUnchanged(userId);
  }

  @Test
  @DisplayName("[GRD-08] 관리자가 등급을 지정하면 그 회원에게 등급 알림이 없다")
  void assignDoesNotNotify() throws Exception {
    assign(userId, body("GOOD", REASON, today.plusDays(1))).andExpect(status().isOk());

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = ?", Integer.class, userId))
        .isZero();
  }

  @Test
  @DisplayName("[GRD-03] Clock이 고정된 오늘에 lockedUntil이 내일이면 200이다")
  void tomorrowIsAccepted() throws Exception {
    assign(userId, body("NORMAL", REASON, today.plusDays(1)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.gradeCode").value("NORMAL"));
  }

  @Test
  @DisplayName("[GRD-03] reason 없이 또는 처리 사유 길이(2~500자) 밖으로 지정하면 400 INVALID_INPUT(field reason)이다")
  void reasonIsValidated() throws Exception {
    String tomorrow = today.plusDays(1).toString();
    Map<String, String> cases =
        Map.of(
            "{\"gradeCode\":\"GOOD\",\"lockedUntil\":\"%s\"}".formatted(tomorrow), REQUIRED,
            body("GOOD", "가", today.plusDays(1)), REASON_MESSAGE,
            body("GOOD", "가".repeat(501), today.plusDays(1)), REASON_MESSAGE);

    for (Map.Entry<String, String> c : cases.entrySet()) {
      assign(userId, c.getKey())
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
          .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(c.getValue())));
    }
    assertUnchanged(userId);
  }

  @Test
  @DisplayName(
      "[GRD-03] grade_policy에 없는 gradeCode로 지정하면 400 INVALID_INPUT(field gradeCode)이고 member와 두 이력은 그대로다")
  void unknownGradeCode() throws Exception {
    for (String gradeCode : List.of("GOLD", "good")) {
      assign(userId, body(gradeCode, REASON, today.plusDays(1)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("gradeCode")))
          .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(UNSELECTABLE)));
    }
    assertUnchanged(userId);
  }

  @Test
  @DisplayName("[MEM-08] 등급 지정이 성공하면 관리자 변경 이력 조회의 최신 항목 action이 GRADE다")
  void historyApiShowsGrade() throws Exception {
    mockMvc
        .perform(
            withToken(post("/api/admin/members/{id}/suspend", userId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}"))
        .andExpect(status().isOk());

    assign(userId, body("GOOD", REASON, today.plusDays(1))).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/admin/members/{id}/history", userId).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].action").value("GRADE"))
        .andExpect(jsonPath("$.content[0].reason").value(REASON))
        .andExpect(jsonPath("$.content[0].adminId").value(adminId))
        .andExpect(jsonPath("$.content[1].action").value("SUSPEND"));
  }

  @Test
  @DisplayName(
      "[MEM-08] reason 없이 지정하면 400 INVALID_INPUT(field reason)이고 member_history 행이 생기지 않는다")
  void reasonRequiredLeavesNoMemberHistory() throws Exception {
    assign(userId, "{\"gradeCode\":\"GOOD\",\"lockedUntil\":\"%s\"}".formatted(today.plusDays(1)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("reason")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));

    assertThat(count("member_history", userId)).isZero();
  }

  @Test
  @DisplayName("[GRD-03] ADMIN 회원에게 지정하면 409 INVALID_STATE이고 이력이 생기지 않는다")
  void adminTargetIsInvalidState() throws Exception {
    long otherAdmin =
        MemberFixture.insert(jdbc, passwordEncoder, "admin2@farm.com", "ADMIN", "ACTIVE");

    assign(otherAdmin, body("GOOD", REASON, today.plusDays(1)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(gradeCodeOf(otherAdmin)).isNull();
    assertThat(count("grade_history", otherAdmin)).isZero();
    assertThat(count("member_history", otherAdmin)).isZero();
  }

  @Test
  @DisplayName("[GRD-03] WITHDRAWN 회원에게 지정하면 409 INVALID_STATE이고 member와 이력은 그대로다")
  void withdrawnTargetIsInvalidState() throws Exception {
    long withdrawn = MemberFixture.insert(jdbc, passwordEncoder, "w@farm.com", "USER", "WITHDRAWN");

    assign(withdrawn, body("GOOD", REASON, today.plusDays(1)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertUnchanged(withdrawn);
  }

  @Test
  @DisplayName("[GRD-03] SUSPENDED 회원에게 지정하면 200이다")
  void suspendedTargetIsAssigned() throws Exception {
    long suspended = MemberFixture.insert(jdbc, passwordEncoder, "s@farm.com", "USER", "SUSPENDED");

    assign(suspended, body("BEST", REASON, today.plusDays(30)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SUSPENDED"))
        .andExpect(jsonPath("$.gradeCode").value("BEST"));

    assertThat(gradeCodeOf(suspended)).isEqualTo("BEST");
    assertThat(count("grade_history", suspended)).isEqualTo(1);
  }

  @Test
  @DisplayName("[GRD-03] 없는 회원 id에 지정하면 404 NOT_FOUND다")
  void unknownMember() throws Exception {
    assign(999_999L, body("GOOD", REASON, today.plusDays(1)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[GRD-03] USER로 로그인해 PUT /api/admin/members/{id}/grade를 호출하면 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    MockHttpSession user = login("user@farm.com");

    mockMvc
        .perform(
            withToken(put("/api/admin/members/{id}/grade", userId))
                .session(user)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("GOOD", REASON, today.plusDays(1))))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertUnchanged(userId);
  }

  private void assertUnchanged(long memberId) {
    Map<String, Object> member =
        jdbc.queryForMap(
            "SELECT grade_code, grade_locked_until FROM member WHERE id = ?", memberId);
    assertThat(member.get("grade_code")).isEqualTo("SPROUT");
    assertThat(member.get("grade_locked_until")).isNull();
    assertThat(count("grade_history", memberId)).isZero();
    assertThat(count("member_history", memberId)).isZero();
  }

  private ResultActions assign(long memberId, String body) throws Exception {
    return mockMvc.perform(
        withToken(put("/api/admin/members/{id}/grade", memberId))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String body(String gradeCode, String reason, LocalDate lockedUntil) {
    return "{\"gradeCode\":\"%s\",\"reason\":\"%s\",\"lockedUntil\":\"%s\"}"
        .formatted(gradeCode, reason, lockedUntil);
  }

  private List<Map<String, Object>> gradeHistory(long memberId) {
    return jdbc.queryForList(
        "SELECT before_grade, after_grade, change_type, reason, locked_until, changed_by"
            + " FROM grade_history WHERE member_id = ? ORDER BY id",
        memberId);
  }

  private String gradeCodeOf(long memberId) {
    return jdbc.queryForObject(
        "SELECT grade_code FROM member WHERE id = ?", String.class, memberId);
  }

  private int count(String table, long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM " + table + " WHERE member_id = ?", Integer.class, memberId);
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
