package com.farmlink.report;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReportCreateApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String CONTENT = "약속한 날에 나오지 않았습니다.";
  private static final long MISSING_ID = 999_999L;
  private static final String UNSELECTABLE = "선택할 수 없는 값이에요. 목록에서 다시 골라 주세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long cId;
  private long adminId;
  private MockHttpSession a;
  private MockHttpSession c;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    aId = MemberFixture.insert(jdbc, encoder, "a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "c@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    a = login("a@farm.com");
    c = login("c@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[RPT-01] A가 사유 유형과 content로 B를 신고하면 201 ReportItem(RECEIVED)이고 report 1행이 생긴다")
  void reportsMember() throws Exception {
    report(a, body(bId, "NO_SHOW", CONTENT, null, null))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.target.id").value(bId))
        .andExpect(jsonPath("$.target.name").value("김농부"))
        .andExpect(jsonPath("$.reasonType").value("NO_SHOW"))
        .andExpect(jsonPath("$.reasonName").value("노쇼"))
        .andExpect(jsonPath("$.content").value(CONTENT))
        .andExpect(jsonPath("$.status").value("RECEIVED"))
        .andExpect(jsonPath("$.createdAt").value("2031-04-01T12:00:00+09:00"))
        .andExpect(jsonPath("$.jobPostId").doesNotExist())
        .andExpect(jsonPath("$.processedAt").doesNotExist());

    assertThat(reportCount(aId, bId)).isEqualTo(1);
    assertThat(
            jdbc.queryForMap(
                "SELECT status, reason_type, content FROM report WHERE reporter_id = ?", aId))
        .containsEntry("status", "RECEIVED")
        .containsEntry("reason_type", "NO_SHOW")
        .containsEntry("content", CONTENT);
  }

  @Test
  @DisplayName(
      "[RPT-01] A가 구인자인 공고에 B가 지원했을 때 jobPostId와 applicationId를 함께 지정해 신고하면 201이고 jobPostId·jobTitle·applicationId가 채워진다")
  void reportsWithJobAndApplication() throws Exception {
    long jobId = JobFixture.insert(jdbc, aId, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, bId, "APPLIED");

    report(a, body(bId, "NO_SHOW", CONTENT, jobId, applicationId))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.jobPostId").value(jobId))
        .andExpect(jsonPath("$.jobTitle").value("사과 수확 일손"))
        .andExpect(jsonPath("$.applicationId").value(applicationId));
  }

  @Test
  @DisplayName("[RPT-01] B의 지원이 CANCELED인 A의 공고를 jobPostId로만 지정해 B를 신고하면 201이다 (지원 이력은 상태 무관)")
  void canceledApplicationIsDealing() throws Exception {
    long jobId = JobFixture.insert(jdbc, aId, "OPEN");
    ApplicationFixture.insert(jdbc, jobId, bId, "CANCELED");

    report(a, body(bId, "NO_SHOW", CONTENT, jobId, null))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.jobPostId").value(jobId));
  }

  @Test
  @DisplayName(
      "[RPT-01] 두 회원 모두 구인자가 아닌 공고나 상대의 지원 이력이 없는 공고를 jobPostId로 지정하면 403 FORBIDDEN이고 신고 행이 없다 (판정 6, D62)")
  void jobOutsideDealingIsForbidden() throws Exception {
    long othersJob = JobFixture.insert(jdbc, cId, "OPEN");
    ApplicationFixture.insert(jdbc, othersJob, bId, "APPLIED");
    long ownJobWithoutApplication = JobFixture.insert(jdbc, aId, "OPEN");

    report(a, body(bId, "NO_SHOW", CONTENT, othersJob, null))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    report(a, body(bId, "NO_SHOW", CONTENT, ownJobWithoutApplication, null))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(reportCount(aId, bId)).isZero();
  }

  @Test
  @DisplayName("[RPT-01] 두 회원 사이의 거래가 아닌 지원을 applicationId로 지정하면 403 FORBIDDEN이다 (판정 6)")
  void applicationOutsideDealingIsForbidden() throws Exception {
    long othersJob = JobFixture.insert(jdbc, cId, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, othersJob, bId, "APPLIED");

    report(a, body(bId, "NO_SHOW", CONTENT, null, applicationId))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(reportCount(aId, bId)).isZero();
  }

  @Test
  @DisplayName("[RPT-01] 없는 jobPostId로 신고하면 400 INVALID_INPUT(field jobPostId)이다 (판정 4, D45)")
  void missingJobIsInvalidInput() throws Exception {
    report(a, body(bId, "NO_SHOW", CONTENT, MISSING_ID, null))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("jobPostId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @Test
  @DisplayName(
      "[RPT-01] 없는 applicationId로 신고하면 400 INVALID_INPUT(field applicationId)이다 (판정 4, D45)")
  void missingApplicationIsInvalidInput() throws Exception {
    report(a, body(bId, "NO_SHOW", CONTENT, null, MISSING_ID))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("applicationId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @Test
  @DisplayName(
      "[RPT-01] 두 회원 사이의 지원과 그 지원의 공고가 아닌 다른 공고를 함께 지정하면 400 INVALID_INPUT(field applicationId)이다 (판정 5)")
  void applicationOfAnotherJobIsInvalidInput() throws Exception {
    long jobId = JobFixture.insert(jdbc, aId, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, bId, "APPLIED");
    long anotherJob = JobFixture.insert(jdbc, aId, "OPEN");
    ApplicationFixture.insert(jdbc, anotherJob, bId, "APPLIED");

    report(a, body(bId, "NO_SHOW", CONTENT, anotherJob, applicationId))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("applicationId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @Test
  @DisplayName(
      "[RPT-01] 두 회원 사이 거래가 아닌 지원과 그 지원의 공고가 아닌 공고를 함께 지정하면 400 INVALID_INPUT(field applicationId)이다 (판정 5가 6보다 앞)")
  void mismatchComesBeforeDealing() throws Exception {
    long othersJob = JobFixture.insert(jdbc, cId, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, othersJob, bId, "APPLIED");
    long anotherJob = JobFixture.insert(jdbc, cId, "OPEN");

    report(a, body(bId, "NO_SHOW", CONTENT, anotherJob, applicationId))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("applicationId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @ParameterizedTest
  @CsvSource({
    "UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REPORT_REASON' AND code = 'ETC', ETC",
    "UPDATE common_code_group SET use_yn = 'N' WHERE group_code = 'REPORT_REASON', NO_SHOW",
    "UPDATE common_code SET use_yn = 'Y' WHERE group_code = 'REPORT_REASON', NOT_A_CODE"
  })
  @DisplayName(
      "[RPT-01] 사용 안 함 코드, 사용 안 함 그룹의 코드, 없는 코드를 reasonType으로 신고하면 400 INVALID_INPUT(field reasonType)이다 (D51)")
  void inactiveReasonIsInvalidInput(String setUpSql, String reasonType) throws Exception {
    jdbc.update(setUpSql);

    report(a, body(bId, reasonType, CONTENT, null, null))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reasonType"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));

    assertThat(reportCount(aId, bId)).isZero();
  }

  @Test
  @DisplayName(
      "[RPT-01] 없는 reasonType과 없는 회원 targetId로 신고하면 400 INVALID_INPUT(field reasonType)이다 (판정 1이 2보다 앞)")
  void reasonComesBeforeTarget() throws Exception {
    report(a, body(MISSING_ID, "NOT_A_CODE", CONTENT, null, null))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reasonType"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @Test
  @DisplayName(
      "[RPT-02] 본인 targetId와 없는 jobPostId로 신고하면 400 INVALID_INPUT(field targetId)이다 (판정 3이 4보다 앞)")
  void selfComesBeforeMissingJob() throws Exception {
    report(a, body(aId, "NO_SHOW", CONTENT, MISSING_ID, null))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("targetId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @Test
  @DisplayName(
      "[RPT-01] A가 B에 낸 RECEIVED 신고가 있을 때 두 회원 사이 거래가 아닌 공고를 지정해 다시 신고하면 403 FORBIDDEN이다 (판정 6이 7보다 앞)")
  void dealingComesBeforeDuplicate() throws Exception {
    ReportFixture.insert(jdbc, aId, bId, LocalDateTime.of(2031, 3, 30, 9, 0));
    long othersJob = JobFixture.insert(jdbc, cId, "OPEN");

    report(a, body(bId, "NO_SHOW", CONTENT, othersJob, null))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @ParameterizedTest
  @CsvSource({"9, 400", "10, 201", "1000, 201", "1001, 400"})
  @DisplayName(
      "[RPT-01] content 길이가 하한 - 1, 하한, 상한, 상한 + 1이면 각각 400, 201, 201, 400(field content)이다 (PRD 6절)")
  void contentLength(int length, int expected) throws Exception {
    long targetId =
        MemberFixture.insert(jdbc, encoder, "t" + length + "@farm.com", "USER", "ACTIVE");

    ResultActions result =
        report(a, body(targetId, "NO_SHOW", "가".repeat(length), null, null))
            .andExpect(status().is(expected));

    if (expected == 400) {
      result
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("content"))
          .andExpect(jsonPath("$.fieldErrors[0].message").value("신고 내용은 10~1,000자로 입력해 주세요."));
      assertThat(reportCount(aId, targetId)).isZero();
    } else {
      assertThat(reportCount(aId, targetId)).isEqualTo(1);
    }
  }

  @Test
  @DisplayName("[RPT-01] ADMIN이 POST /api/reports를 호출하면 403 FORBIDDEN이다")
  void adminCannotReport() throws Exception {
    report(admin, body(bId, "NO_SHOW", CONTENT, null, null))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM report", Integer.class)).isZero();
  }

  @Test
  @DisplayName("[RPT-01] 비로그인이 CSRF 토큰과 함께 POST /api/reports를 호출하면 401 UNAUTHORIZED다")
  void anonymousIsUnauthorized() throws Exception {
    mockMvc
        .perform(
            withToken(post("/api/reports"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(bId, "NO_SHOW", CONTENT, null, null)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[RPT-01] (E-12) 탈퇴한 대상을 신고하면 201이고 target.name은 탈퇴회원이다")
  void withdrawnTargetIsAllowed() throws Exception {
    long withdrawnId = MemberFixture.insert(jdbc, encoder, "w@farm.com", "USER", "WITHDRAWN");
    jdbc.update(
        "UPDATE member SET name = '탈퇴회원', phone = NULL, email = ? WHERE id = ?",
        "withdrawn_" + withdrawnId + "@deleted.local",
        withdrawnId);

    report(a, body(withdrawnId, "NO_SHOW", CONTENT, null, null))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.target.id").value(withdrawnId))
        .andExpect(jsonPath("$.target.name").value("탈퇴회원"));
  }

  @Test
  @DisplayName("[RPT-02] targetId에 자기 자신을 넣어 신고하면 400 INVALID_INPUT(field targetId)이다")
  void selfIsInvalidInput() throws Exception {
    report(a, body(aId, "NO_SHOW", CONTENT, null, null))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("targetId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));

    assertThat(reportCount(aId, aId)).isZero();
  }

  @Test
  @DisplayName("[RPT-02] ADMIN 회원을 신고하면 400 INVALID_INPUT(field targetId)이다")
  void adminTargetIsInvalidInput() throws Exception {
    report(a, body(adminId, "NO_SHOW", CONTENT, null, null))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("targetId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));

    assertThat(reportCount(aId, adminId)).isZero();
  }

  @Test
  @DisplayName("[RPT-02] 없는 회원 id를 신고하면 404 NOT_FOUND다")
  void missingTargetIsNotFound() throws Exception {
    report(a, body(MISSING_ID, "NO_SHOW", CONTENT, null, null))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[RPT-02] A가 B에 낸 RECEIVED 신고가 있을 때 A가 B를 다시 신고하면 409 DUPLICATE이고 RECEIVED 신고는 1행이다")
  void duplicateIsConflict() throws Exception {
    report(a, body(bId, "NO_SHOW", CONTENT, null, null)).andExpect(status().isCreated());

    report(a, body(bId, "ABUSE", CONTENT, null, null))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"));

    assertThat(receivedCount(aId, bId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[RPT-02] A가 B에 낸 RECEIVED 신고가 있어도 C가 B를 신고하면 201이다 (중복은 신고자별)")
  void duplicateIsPerReporter() throws Exception {
    ReportFixture.insert(jdbc, aId, bId, LocalDateTime.of(2031, 3, 30, 9, 0));

    report(c, body(bId, "NO_SHOW", CONTENT, null, null)).andExpect(status().isCreated());

    assertThat(receivedCount(cId, bId)).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"ACCEPTED", "DISMISSED"})
  @DisplayName("[RPT-02] A가 B에 낸 신고가 ACCEPTED 또는 DISMISSED이면 A가 B를 다시 신고할 때 201이다")
  void processedReportAllowsAnother(String processed) throws Exception {
    ReportFixture.insertProcessed(
        jdbc,
        aId,
        bId,
        processed,
        adminId,
        LocalDateTime.of(2031, 3, 30, 9, 0),
        LocalDateTime.of(2031, 3, 31, 9, 0));

    report(a, body(bId, "NO_SHOW", CONTENT, null, null))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("RECEIVED"));

    assertThat(reportCount(aId, bId)).isEqualTo(2);
    assertThat(receivedCount(aId, bId)).isEqualTo(1);
  }

  private int reportCount(long reporterId, long targetId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM report WHERE reporter_id = ? AND target_id = ?",
        Integer.class,
        reporterId,
        targetId);
  }

  private int receivedCount(long reporterId, long targetId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM report WHERE reporter_id = ? AND target_id = ? AND status = 'RECEIVED'",
        Integer.class,
        reporterId,
        targetId);
  }

  private static String body(
      long targetId, String reasonType, String content, Long jobPostId, Long applicationId) {
    return """
    {"targetId":%d,"reasonType":"%s","content":"%s","jobPostId":%s,"applicationId":%s}
    """
        .formatted(targetId, reasonType, content, jobPostId, applicationId);
  }

  private ResultActions report(MockHttpSession session, String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/reports"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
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
