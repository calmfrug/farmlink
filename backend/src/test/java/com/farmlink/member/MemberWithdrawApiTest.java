package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.dto.MemberInputRules;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReviewFixture;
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
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class MemberWithdrawApiTest extends IntegrationTestBase {

  private static final String EMAIL = "withdraw@farm.com";
  private static final String OTHER_EMAIL = "withdraw-other@farm.com";
  private static final String ME = "/api/members/me";
  private static final String WRONG_PASSWORD = "wrong1234";
  private static final LocalDateTime FINISHED_AT = LocalDateTime.of(2031, 4, 1, 18, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  private final JsonMapper json = JsonMapper.builder().build();
  private long memberId;
  private long otherId;

  @BeforeEach
  void setUp() {
    memberId = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, passwordEncoder, OTHER_EMAIL, "USER", "ACTIVE");
  }

  @Test
  @DisplayName("[MEM-04] 진행 중 건이 없는 USER가 올바른 비밀번호로 탈퇴하면 204이고 비식별·WITHDRAWN·withdrawn_at이 기록된다")
  void withdrawsAndAnonymizes() throws Exception {
    jdbc.update("UPDATE member SET region_code = '46' WHERE id = ?", memberId);
    String passwordHash = column("password");

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT email, name, phone, status, withdrawn_at, region_code, password FROM member"
                + " WHERE id = ?",
            memberId);
    assertThat(row.get("email")).isEqualTo("withdrawn_" + memberId + "@deleted.local");
    assertThat(row.get("name")).isEqualTo("탈퇴회원");
    assertThat(row.get("phone")).isNull();
    assertThat(row.get("status")).isEqualTo("WITHDRAWN");
    assertThat(row.get("withdrawn_at")).isNotNull();
    assertThat(row.get("region_code")).isEqualTo("46");
    assertThat(row.get("password")).isEqualTo(passwordHash);
  }

  @Test
  @DisplayName(
      "[MEM-04] 탈퇴한 요청의 세션으로 GET /api/members/me를 부르면 401 UNAUTHORIZED이고 탈퇴 응답이 JSESSIONID·XSRF-TOKEN 쿠키를 지운다")
  void withdrawEndsCurrentSession() throws Exception {
    MockHttpSession session = login(EMAIL);

    MockHttpServletResponse response =
        withdraw(session, PASSWORD).andExpect(status().isNoContent()).andReturn().getResponse();

    assertThat(session.isInvalid()).isTrue();
    assertThat(response.getHeaders("Set-Cookie"))
        .filteredOn(c -> c.startsWith("JSESSIONID="))
        .singleElement()
        .satisfies(c -> assertThat(c).contains("Max-Age=0"));
    assertThat(response.getHeaders("Set-Cookie"))
        .filteredOn(c -> c.startsWith("XSRF-TOKEN="))
        .singleElement()
        .satisfies(c -> assertThat(c).contains("Max-Age=0"));
    mockMvc
        .perform(get(ME).session(session))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName(
      "[MEM-04] (E-15) 작업자로 낸 APPLIED 지원 2건은 탈퇴하면 CANCELED(SYSTEM)이고 cancel_reason은 null이다")
  void cancelsAppliedApplications() throws Exception {
    long firstJob = JobFixture.insert(jdbc, otherId, "OPEN");
    long secondJob = JobFixture.insert(jdbc, otherId, "OPEN");
    long first = ApplicationFixture.insert(jdbc, firstJob, memberId, "APPLIED");
    long second = ApplicationFixture.insert(jdbc, secondJob, memberId, "APPLIED");

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    for (long id : List.of(first, second)) {
      Map<String, Object> row =
          jdbc.queryForMap(
              "SELECT status, canceled_by, canceled_at, cancel_reason FROM job_application"
                  + " WHERE id = ?",
              id);
      assertThat(row.get("status")).isEqualTo("CANCELED");
      assertThat(row.get("canceled_by")).isEqualTo("SYSTEM");
      assertThat(row.get("canceled_at")).isNotNull();
      assertThat(row.get("cancel_reason")).isNull();
    }
  }

  @Test
  @DisplayName("[MEM-04] 다른 회원이 작업자로 낸 APPLIED 지원은 탈퇴해도 APPLIED로 남는다")
  void keepsOtherMembersApplications() throws Exception {
    long jobId = JobFixture.insert(jdbc, otherId, "OPEN");
    long thirdId = MemberFixture.insert(jdbc, passwordEncoder, "third@farm.com", "USER", "ACTIVE");
    long mine = ApplicationFixture.insert(jdbc, jobId, memberId, "APPLIED");
    long others = ApplicationFixture.insert(jdbc, jobId, thirdId, "APPLIED");

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    assertThat(applicationStatus(mine)).isEqualTo("CANCELED");
    assertThat(applicationStatus(others)).isEqualTo("APPLIED");
  }

  @Test
  @DisplayName("[MEM-04] COMPLETED 지원, PAID 정산, 받은 평가가 있는 회원이 탈퇴해도 지원·정산·평가 행이 그대로 남는다")
  void keepsHistory() throws Exception {
    long jobId = JobFixture.insert(jdbc, otherId, "COMPLETED");
    long applicationId =
        ApplicationFixture.insertFinished(jdbc, jobId, memberId, "COMPLETED", FINISHED_AT);
    long settlementId =
        SettlementFixture.insert(jdbc, applicationId, otherId, memberId, 120000, 1, "PAID");
    long reviewId = ReviewFixture.insert(jdbc, applicationId, otherId, memberId, 5, FINISHED_AT);

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    assertThat(memberStatus()).isEqualTo("WITHDRAWN");
    assertThat(
            jdbc.queryForMap(
                "SELECT applicant_id, status FROM job_application WHERE id = ?", applicationId))
        .containsEntry("applicant_id", memberId)
        .containsEntry("status", "COMPLETED");
    assertThat(
            jdbc.queryForMap(
                "SELECT worker_id, status, amount FROM settlement WHERE id = ?", settlementId))
        .containsEntry("worker_id", memberId)
        .containsEntry("status", "PAID")
        .containsEntry("amount", 120000);
    assertThat(jdbc.queryForMap("SELECT reviewee_id, rating FROM review WHERE id = ?", reviewId))
        .containsEntry("reviewee_id", memberId)
        .containsEntry("rating", 5);
  }

  @Test
  @DisplayName("[MEM-04] 탈퇴한 회원의 원래 이메일로 가입하면 201이다")
  void originalEmailCanSignUpAgain() throws Exception {
    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    mockMvc
        .perform(
            withToken(post("/api/auth/signup"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"email\":\"%s\",\"password\":\"farmpass1234\",\"name\":\"김농부\",\"phone\":\"010-1234-5678\",\"agreeTerms\":true,\"agreePrivacy\":true}"
                        .formatted(EMAIL)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.email").value(EMAIL));
  }

  @Test
  @DisplayName("[MEM-04] 틀린 비밀번호로 탈퇴하면 400 INVALID_INPUT(password)이고 회원 상태가 그대로다")
  void wrongPassword() throws Exception {
    withdraw(login(EMAIL), WRONG_PASSWORD)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("password")))
        .andExpect(
            jsonPath("$.fieldErrors[0].message").value(MemberInputRules.PASSWORD_MISMATCH_MESSAGE));

    assertThat(memberStatus()).isEqualTo("ACTIVE");
    assertThat(column("email")).isEqualTo(EMAIL);
    assertThat(column("name")).isEqualTo("김농부");
  }

  @Test
  @DisplayName("[MEM-04] 빈 password로 탈퇴하면 400 INVALID_INPUT(password)이고 필수 문구다")
  void emptyPassword() throws Exception {
    withdraw(login(EMAIL), "")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("password")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MemberInputRules.REQUIRED));

    assertThat(memberStatus()).isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("[MEM-04] ADMIN 로그인으로 탈퇴하면 403 FORBIDDEN이고 상태가 그대로다")
  void adminForbidden() throws Exception {
    long adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");

    withdraw(login("admin@farm.com"), PASSWORD)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, adminId))
        .isEqualTo("ACTIVE");
  }

  @Test
  @DisplayName("[MEM-05] 본인의 OPEN 공고가 있는 회원이 틀린 비밀번호로 탈퇴하면 400 INVALID_INPUT(password)다")
  void passwordCheckedBeforeWithdrawGuards() throws Exception {
    JobFixture.insert(jdbc, memberId, "OPEN");

    withdraw(login(EMAIL), WRONG_PASSWORD)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("password")))
        .andExpect(
            jsonPath("$.fieldErrors[0].message").value(MemberInputRules.PASSWORD_MISMATCH_MESSAGE));
  }

  @ParameterizedTest
  @ValueSource(strings = {"OPEN", "CLOSED"})
  @DisplayName("[MEM-05] 본인의 진행 중 공고(OPEN·CLOSED)가 있으면 탈퇴는 409 WITHDRAW_BLOCKED이고 상태가 그대로다")
  void blockedByInProgressJob(String jobStatus) throws Exception {
    JobFixture.insert(jdbc, memberId, jobStatus);

    expectBlocked();
  }

  @Test
  @DisplayName("[MEM-05] 본인의 공고가 COMPLETED·CANCELED뿐이면 탈퇴는 204다")
  void finishedJobsDoNotBlock() throws Exception {
    JobFixture.insert(jdbc, memberId, "COMPLETED");
    JobFixture.insert(jdbc, memberId, "CANCELED");

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    assertThat(memberStatus()).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName("[MEM-05] 본인의 공고가 HIDDEN뿐이면 탈퇴는 204다")
  void hiddenJobsDoNotBlock() throws Exception {
    JobFixture.insert(jdbc, memberId, "HIDDEN");

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    assertThat(memberStatus()).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName("[MEM-05] 다른 회원의 진행 중 공고는 탈퇴를 막지 않는다")
  void othersJobDoesNotBlock() throws Exception {
    JobFixture.insert(jdbc, otherId, "OPEN");

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    assertThat(memberStatus()).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName("[MEM-05] 작업자로 ACCEPTED 지원이 있으면 탈퇴는 409 WITHDRAW_BLOCKED다")
  void blockedByAcceptedApplication() throws Exception {
    long jobId = JobFixture.insert(jdbc, otherId, "COMPLETED");
    ApplicationFixture.insert(jdbc, jobId, memberId, "ACCEPTED");

    expectBlocked();
  }

  @Test
  @DisplayName("[MEM-05] 구인자로 UNPAID 정산이 있으면 탈퇴는 409 WITHDRAW_BLOCKED다")
  void blockedByUnpaidAsPoster() throws Exception {
    long jobId = JobFixture.insert(jdbc, memberId, "COMPLETED");
    long applicationId =
        ApplicationFixture.insertFinished(jdbc, jobId, otherId, "COMPLETED", FINISHED_AT);
    SettlementFixture.insert(jdbc, applicationId, memberId, otherId, 120000, 1, "UNPAID");

    expectBlocked();
  }

  @Test
  @DisplayName("[MEM-05] 작업자로 받을 UNPAID 정산이 있어도 탈퇴는 204이고, 정산은 남아 구인자가 목록에서 보고 지급 완료로 표시할 수 있다")
  void unpaidAsWorkerDoesNotBlock() throws Exception {
    long jobId = JobFixture.insert(jdbc, otherId, "COMPLETED");
    long applicationId =
        ApplicationFixture.insertFinished(jdbc, jobId, memberId, "COMPLETED", FINISHED_AT);
    long settlementId =
        SettlementFixture.insert(jdbc, applicationId, otherId, memberId, 120000, 1, "UNPAID");

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    assertThat(memberStatus()).isEqualTo("WITHDRAWN");
    MockHttpSession poster = login(OTHER_EMAIL);
    mockMvc
        .perform(get("/api/settlements").param("as", "POSTER").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(settlementId))
        .andExpect(jsonPath("$.content[0].status").value("UNPAID"))
        .andExpect(jsonPath("$.content[0].amount").value(120000))
        .andExpect(jsonPath("$.content[0].worker.name").value("탈퇴회원"));
    mockMvc
        .perform(withToken(post("/api/settlements/{id}/paid", settlementId)).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"));
  }

  @Test
  @DisplayName("[MEM-05] 구인자·작업자 정산이 모두 PAID면 탈퇴는 204다")
  void paidSettlementsDoNotBlock() throws Exception {
    long myJob = JobFixture.insert(jdbc, memberId, "COMPLETED");
    long asPoster =
        ApplicationFixture.insertFinished(jdbc, myJob, otherId, "COMPLETED", FINISHED_AT);
    SettlementFixture.insert(jdbc, asPoster, memberId, otherId, 120000, 1, "PAID");
    long otherJob = JobFixture.insert(jdbc, otherId, "COMPLETED");
    long asWorker =
        ApplicationFixture.insertFinished(jdbc, otherJob, memberId, "COMPLETED", FINISHED_AT);
    SettlementFixture.insert(jdbc, asWorker, otherId, memberId, 120000, 1, "PAID");

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    assertThat(memberStatus()).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName("[MEM-05] 다른 회원끼리의 UNPAID 정산은 탈퇴를 막지 않는다")
  void othersUnpaidDoesNotBlock() throws Exception {
    long thirdId = MemberFixture.insert(jdbc, passwordEncoder, "third@farm.com", "USER", "ACTIVE");
    long jobId = JobFixture.insert(jdbc, otherId, "COMPLETED");
    long applicationId =
        ApplicationFixture.insertFinished(jdbc, jobId, thirdId, "COMPLETED", FINISHED_AT);
    SettlementFixture.insert(jdbc, applicationId, otherId, thirdId, 120000, 1, "UNPAID");

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    assertThat(memberStatus()).isEqualTo("WITHDRAWN");
  }

  @Test
  @DisplayName(
      "[MEM-04] 탈퇴하면 그 회원의 member_history changes 안 email·name·phone의 있는 before·after 값만 null이 되고 다른 키와 다른 회원의 이력은 그대로다")
  void anonymizesMemberHistory() throws Exception {
    long adminId =
        MemberFixture.insert(jdbc, passwordEncoder, "withdraw-admin@farm.com", "ADMIN", "ACTIVE");
    String created =
        """
        {"email":{"after":"withdraw@farm.com"},"name":{"after":"김농부"},\
        "phone":{"after":"010-1234-5678"},"regionCode":{"after":"46"},\
        "memberType":{"after":"USER"},"gradeCode":{"after":"SPROUT"}}\
        """;
    String updated =
        """
        {"name":{"before":"김농부","after":"박농부"},"phone":{"before":"010-1234-5678","after":null},\
        "regionCode":{"before":"46","after":"11"}}\
        """;
    String emailOnly = "{\"email\":{\"before\":\"old@farm.com\",\"after\":\"withdraw@farm.com\"}}";
    String suspended =
        "{\"status\":{\"before\":\"ACTIVE\",\"after\":\"SUSPENDED\"},\"reason\":\"신고 누적\"}";
    long createdId = history(memberId, adminId, "CREATE", created);
    long updatedId = history(memberId, adminId, "UPDATE", updated);
    long emailOnlyId = history(memberId, adminId, "UPDATE", emailOnly);
    long suspendedId = history(memberId, adminId, "SUSPEND", suspended);
    long otherHistoryId = history(otherId, adminId, "UPDATE", updated);

    withdraw(login(EMAIL), PASSWORD).andExpect(status().isNoContent());

    assertThat(historyChanges(createdId))
        .isEqualTo(
            json.readTree(
                """
                {"email":{"after":null},"name":{"after":null},"phone":{"after":null},\
                "regionCode":{"after":"46"},"memberType":{"after":"USER"},\
                "gradeCode":{"after":"SPROUT"}}\
                """));
    assertThat(historyChanges(updatedId))
        .isEqualTo(
            json.readTree(
                """
                {"name":{"before":null,"after":null},"phone":{"before":null,"after":null},\
                "regionCode":{"before":"46","after":"11"}}\
                """));
    assertThat(historyChanges(emailOnlyId))
        .isEqualTo(json.readTree("{\"email\":{\"before\":null,\"after\":null}}"));
    assertThat(historyChanges(suspendedId)).isEqualTo(json.readTree(suspended));
    assertThat(historyChanges(otherHistoryId)).isEqualTo(json.readTree(updated));
    assertThat(
            jdbc.queryForObject(
                "SELECT reason FROM member_history WHERE id = ?", String.class, createdId))
        .isEqualTo("등록 사유");
  }

  private void expectBlocked() throws Exception {
    withdraw(login(EMAIL), PASSWORD)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("WITHDRAW_BLOCKED"));

    assertThat(memberStatus()).isEqualTo("ACTIVE");
    assertThat(column("email")).isEqualTo(EMAIL);
  }

  private long history(long targetId, long adminId, String action, String changes) {
    GeneratedKeyHolder key = new GeneratedKeyHolder();
    jdbc.update(
        con -> {
          var ps =
              con.prepareStatement(
                  "INSERT INTO member_history (member_id, admin_id, action, changes, reason,"
                      + " created_at) VALUES (?, ?, ?, ?, '등록 사유', ?)",
                  new String[] {"id"});
          ps.setLong(1, targetId);
          ps.setLong(2, adminId);
          ps.setString(3, action);
          ps.setString(4, changes);
          ps.setObject(5, FINISHED_AT);
          return ps;
        },
        key);
    return key.getKey().longValue();
  }

  private JsonNode historyChanges(long historyId) {
    return json.readTree(
        jdbc.queryForObject(
            "SELECT changes FROM member_history WHERE id = ?", String.class, historyId));
  }

  private String memberStatus() {
    return column("status");
  }

  private String column(String name) {
    return jdbc.queryForObject(
        "SELECT " + name + " FROM member WHERE id = ?", String.class, memberId);
  }

  private String applicationStatus(long id) {
    return jdbc.queryForObject("SELECT status FROM job_application WHERE id = ?", String.class, id);
  }

  private ResultActions withdraw(MockHttpSession session, String password) throws Exception {
    return mockMvc.perform(
        withToken(delete(ME))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"%s\"}".formatted(password)));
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
