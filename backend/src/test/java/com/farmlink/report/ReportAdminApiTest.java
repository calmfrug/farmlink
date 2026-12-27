package com.farmlink.report;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReportAdminApiTest extends IntegrationTestBase {

  private static final long MISSING_ID = 999_999L;
  private static final String COMMENT = "노쇼 이력과 신고 내용이 일치해 승인합니다.";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String COMMENT_LENGTH = "사유는 2~500자로 입력하세요.";
  private static final String PERIOD_ORDER = "시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.";
  private static final String PERIOD_MAX = "기간은 최대 366일까지 고를 수 있습니다.";
  private static final String DATE_RANGE = "선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long cId;
  private long dId;
  private long adminId;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    aId = MemberFixture.insert(jdbc, encoder, "a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "c@farm.com", "USER", "ACTIVE");
    dId = MemberFixture.insert(jdbc, encoder, "d@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[RPT-04] 상태·사유 유형·접수일이 다른 신고들을 status·reasonType·from·to로 조회하면 조건에 맞는 신고만 최신순으로 온다")
  void searchFiltersNewestFirst() throws Exception {
    long newer = report(aId, cId, "NO_SHOW", at(2031, 3, 20));
    long older = report(aId, bId, "NO_SHOW", at(2031, 3, 10));
    ReportFixture.insertProcessed(
        jdbc, aId, dId, "ACCEPTED", adminId, at(2031, 3, 15), at(2031, 3, 16));
    report(bId, aId, "ABUSE", at(2031, 3, 15));
    report(bId, cId, "NO_SHOW", at(2031, 4, 2));
    report(cId, aId, "NO_SHOW", at(2031, 2, 28));

    mockMvc
        .perform(
            get("/api/admin/reports")
                .param("status", "RECEIVED")
                .param("reasonType", "NO_SHOW")
                .param("from", "2031-03-01")
                .param("to", "2031-03-31")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[0].id").value(newer))
        .andExpect(jsonPath("$.content[0].target.id").value(cId))
        .andExpect(jsonPath("$.content[0].target.name").value("김농부"))
        .andExpect(jsonPath("$.content[0].reasonName").value("노쇼"))
        .andExpect(jsonPath("$.content[1].id").value(older));
  }

  @Test
  @DisplayName("[RPT-04] 첫 쪽이 가득 차면 관리자 신고 건수는 status·reasonType·기간 조건을 모두 적용한 수다")
  void searchCountAppliesAllConditions() throws Exception {
    report(aId, cId, "NO_SHOW", at(2031, 3, 20));
    report(aId, bId, "NO_SHOW", at(2031, 3, 10));
    ReportFixture.insertProcessed(
        jdbc, aId, dId, "ACCEPTED", adminId, at(2031, 3, 15), at(2031, 3, 16));
    report(bId, aId, "ABUSE", at(2031, 3, 15));
    report(bId, cId, "NO_SHOW", at(2031, 4, 2));
    report(cId, aId, "NO_SHOW", at(2031, 2, 28));

    mockMvc
        .perform(
            get("/api/admin/reports")
                .param("status", "RECEIVED")
                .param("reasonType", "NO_SHOW")
                .param("from", "2031-03-01")
                .param("to", "2031-03-31")
                .param("size", "1")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[RPT-04] from이 to보다 늦으면 GET /api/admin/reports는 400 INVALID_INPUT(field to)이다")
  void fromAfterToIsInvalid() throws Exception {
    mockMvc
        .perform(
            get("/api/admin/reports")
                .param("from", "2031-03-10")
                .param("to", "2031-03-09")
                .session(admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("to"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(PERIOD_ORDER));
  }

  @Test
  @DisplayName(
      "[RPT-04] created_at이 from 00:00:00, to 23:59:59, to + 1일 00:00:00인 신고를 from~to로 조회하면 앞의 두 건만 온다 (D67)")
  void periodIncludesBothEnds() throws Exception {
    long first = report(aId, bId, "NO_SHOW", LocalDateTime.of(2031, 3, 1, 0, 0, 0));
    long last = report(aId, cId, "NO_SHOW", LocalDateTime.of(2031, 3, 31, 23, 59, 59));
    report(aId, dId, "NO_SHOW", LocalDateTime.of(2031, 4, 1, 0, 0, 0));

    mockMvc
        .perform(
            get("/api/admin/reports")
                .param("from", "2031-03-01")
                .param("to", "2031-03-31")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].id").value(last))
        .andExpect(jsonPath("$.content[1].id").value(first));
  }

  @Test
  @DisplayName(
      "[RPT-04] 양 끝 포함 366일인 from~to는 200이고 하루 긴 367일은 400 INVALID_INPUT(field to)이다 (D67)")
  void periodMaxDays() throws Exception {
    mockMvc
        .perform(
            get("/api/admin/reports")
                .param("from", "2031-01-01")
                .param("to", "2032-01-01")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));

    mockMvc
        .perform(
            get("/api/admin/reports")
                .param("from", "2031-01-01")
                .param("to", "2032-01-02")
                .session(admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("to"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(PERIOD_MAX));
  }

  @Test
  @DisplayName(
      "[RPT-04] from 없이 to = 9999-12-31이면 200이고 from = 0999-12-31이면 400 INVALID_INPUT(field from)이다 (D166)")
  void periodWithinMysqlDateRange() throws Exception {
    long last = report(aId, bId, "NO_SHOW", LocalDateTime.of(9999, 12, 31, 23, 59, 59));

    mockMvc
        .perform(get("/api/admin/reports").param("to", "9999-12-31").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(last));

    mockMvc
        .perform(get("/api/admin/reports").param("from", "0999-12-31").session(admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("from"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(DATE_RANGE));
  }

  @ParameterizedTest
  @CsvSource({
    "0999-12-31, +999999999-12-31, from",
    ", +999999999-12-31, to",
    "2031-03-01, +10000-01-01, to"
  })
  @DisplayName(
      "[RPT-04] from·to가 MySQL DATE 범위 밖이면 400 INVALID_INPUT이고 둘 다 밖이면 field from 하나만 온다 (D166)")
  void dateOutOfMysqlRangeIsInvalid(String from, String to, String field) throws Exception {
    MockHttpServletRequestBuilder request = get("/api/admin/reports").param("to", to);
    if (from != null) {
      request.param("from", from);
    }
    mockMvc
        .perform(request.session(admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value(field))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(DATE_RANGE));
  }

  @Test
  @DisplayName("[RPT-04] USER가 관리자 신고 API 4개를 각각 호출하면 모두 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    long id = report(aId, bId, "NO_SHOW", at(2031, 3, 10));
    MockHttpSession user = login("c@farm.com");

    mockMvc
        .perform(get("/api/admin/reports").session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(get("/api/admin/reports/{id}", id).session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    process(user, id, "accept", commentBody(COMMENT))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    process(user, id, "dismiss", commentBody(COMMENT))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    assertThat(statusOf(id)).isEqualTo("RECEIVED");
  }

  @Test
  @DisplayName(
      "[RPT-04] jobPostId·applicationId를 지정한 신고를 상세 조회하면 reporter·target(status, gradeCode)·jobTitle·applicationId가 채워진다")
  void detailFillsPartiesAndDealingRefs() throws Exception {
    jdbc.update("UPDATE member SET status = 'SUSPENDED', grade_code = 'GOOD' WHERE id = ?", bId);
    long jobId = JobFixture.insert(jdbc, aId, "CLOSED");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, bId, "NO_SHOW");
    long id =
        ReportFixture.insert(jdbc, aId, bId, "NO_SHOW", jobId, applicationId, at(2031, 3, 10));

    mockMvc
        .perform(get("/api/admin/reports/{id}", id).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.status").value("RECEIVED"))
        .andExpect(jsonPath("$.reasonType").value("NO_SHOW"))
        .andExpect(jsonPath("$.reasonName").value("노쇼"))
        .andExpect(jsonPath("$.reporter.id").value(aId))
        .andExpect(jsonPath("$.reporter.name").value("김농부"))
        .andExpect(jsonPath("$.reporter.status").value("ACTIVE"))
        .andExpect(jsonPath("$.reporter.gradeCode").value("SPROUT"))
        .andExpect(jsonPath("$.target.id").value(bId))
        .andExpect(jsonPath("$.target.name").value("김농부"))
        .andExpect(jsonPath("$.target.status").value("SUSPENDED"))
        .andExpect(jsonPath("$.target.gradeCode").value("GOOD"))
        .andExpect(jsonPath("$.jobPostId").value(jobId))
        .andExpect(jsonPath("$.jobTitle").value("사과 수확 일손"))
        .andExpect(jsonPath("$.applicationId").value(applicationId))
        .andExpect(jsonPath("$.createdAt").value("2031-03-10T09:00:00+09:00"));
  }

  @Test
  @DisplayName("[RPT-04] 없는 신고 id로 상세 조회·승인·기각하면 404 NOT_FOUND이다")
  void missingReportIsNotFound() throws Exception {
    mockMvc
        .perform(get("/api/admin/reports/{id}", MISSING_ID).session(admin))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    process(admin, MISSING_ID, "accept", commentBody(COMMENT))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    process(admin, MISSING_ID, "dismiss", commentBody(COMMENT))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName(
      "[RPT-04] RECEIVED 신고를 사유와 함께 기각하면 DISMISSED, admin_id, admin_comment, processed_at이 남고 block_id는 NULL이며 member_block 행이 없다")
  void dismissRecordsProcessing() throws Exception {
    long id = report(aId, bId, "NO_SHOW", at(2031, 3, 10));

    process(admin, id, "dismiss", commentBody(COMMENT))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.status").value("DISMISSED"))
        .andExpect(jsonPath("$.adminComment").value(COMMENT))
        .andExpect(jsonPath("$.admin.id").value(adminId))
        .andExpect(jsonPath("$.processedAt").isNotEmpty())
        .andExpect(jsonPath("$.blockId").doesNotExist());

    Map<String, Object> row = reportRow(id);
    assertThat(row.get("status")).isEqualTo("DISMISSED");
    assertThat(row.get("admin_id")).isEqualTo(adminId);
    assertThat(row.get("admin_comment")).isEqualTo(COMMENT);
    assertThat(row.get("processed_at")).isNotNull();
    assertThat(row.get("block_id")).isNull();
    assertThat(blockCount()).isZero();
  }

  @ParameterizedTest(name = "{0} {2}")
  @MethodSource("invalidComments")
  @DisplayName(
      "[RPT-04] RECEIVED 신고를 comment 없이 또는 처리 사유 길이 밖으로 승인·기각하면 400 INVALID_INPUT(field comment)이다")
  void invalidCommentIsInvalidInput(String action, String body, String message) throws Exception {
    long id = report(aId, bId, "NO_SHOW", at(2031, 3, 10));

    process(admin, id, action, body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("comment"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));
    assertThat(statusOf(id)).isEqualTo("RECEIVED");
  }

  static Stream<Arguments> invalidComments() {
    String tooLong = "가".repeat(501);
    return Stream.of("accept", "dismiss")
        .flatMap(action ->
            Stream.of(
                Arguments.of(action, "{}", REQUIRED),
                Arguments.of(action, commentBody("   "), REQUIRED),
                Arguments.of(action, commentBody("가"), COMMENT_LENGTH),
                Arguments.of(action, commentBody(tooLong), COMMENT_LENGTH)));
  }

  @ParameterizedTest(name = "{0} 신고 {1}")
  @CsvSource({"ACCEPTED, accept", "ACCEPTED, dismiss", "DISMISSED, accept", "DISMISSED, dismiss"})
  @DisplayName("[RPT-04] ACCEPTED 또는 DISMISSED 신고를 승인·기각하면 409 INVALID_STATE이다")
  void processedReportIsInvalidState(String current, String action) throws Exception {
    long id =
        ReportFixture.insertProcessed(
            jdbc, aId, bId, current, adminId, at(2031, 3, 10), at(2031, 3, 11));

    process(admin, id, action, commentBody(COMMENT))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    assertThat(statusOf(id)).isEqualTo(current);
    assertThat(blockCount()).isZero();
  }

  @Test
  @DisplayName("[RPT-04] (E-12) 대상이 WITHDRAWN인 RECEIVED 신고를 기각하면 200 DISMISSED이다")
  void dismissWithdrawnTarget() throws Exception {
    long withdrawnId = MemberFixture.insert(jdbc, encoder, "gone@farm.com", "USER", "WITHDRAWN");
    long id = report(aId, withdrawnId, "NO_SHOW", at(2031, 3, 10));

    process(admin, id, "dismiss", commentBody(COMMENT))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DISMISSED"))
        .andExpect(jsonPath("$.target.status").value("WITHDRAWN"));
    assertThat(statusOf(id)).isEqualTo("DISMISSED");
  }

  @Test
  @DisplayName(
      "[RPT-05] 활성 차단이 없는 두 ACTIVE 회원의 신고를 승인하면 ACCEPTED이고 member_block 1행이 생기며 응답 blockId와 report.block_id가 그 id다")
  void acceptCreatesBlock() throws Exception {
    long id = report(bId, aId, "NO_SHOW", at(2031, 3, 10));

    String body =
        process(admin, id, "accept", commentBody(COMMENT))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ACCEPTED"))
            .andExpect(jsonPath("$.adminComment").value(COMMENT))
            .andExpect(jsonPath("$.admin.id").value(adminId))
            .andExpect(jsonPath("$.blockId").isNumber())
            .andReturn()
            .getResponse()
            .getContentAsString();

    Map<String, Object> block = jdbc.queryForMap("SELECT * FROM member_block");
    assertThat(blockCount()).isEqualTo(1);
    assertThat(block.get("member_low_id")).isEqualTo(Math.min(aId, bId));
    assertThat(block.get("member_high_id")).isEqualTo(Math.max(aId, bId));
    assertThat(block.get("reason")).isEqualTo(COMMENT);
    assertThat(block.get("blocked_by")).isEqualTo(adminId);
    assertThat(block.get("report_id")).isEqualTo(id);
    assertThat(block.get("released_at")).isNull();
    long blockId = ((Number) block.get("id")).longValue();
    assertThat(JsonPath.<Number>read(body, "$.blockId").longValue()).isEqualTo(blockId);
    Map<String, Object> row = reportRow(id);
    assertThat(row.get("status")).isEqualTo("ACCEPTED");
    assertThat(row.get("block_id")).isEqualTo(blockId);
    assertThat(row.get("admin_id")).isEqualTo(adminId);
    assertThat(row.get("processed_at")).isNotNull();
  }

  @Test
  @DisplayName(
      "[RPT-05] A와 B 사이 활성 차단 1건과 A와 C 사이 해제된 차단 1건이 있을 때 관리자가 A(low 쪽)와 B(high 쪽)의 회원 상세를 보면 activity.activeBlockCount는 각각 1이다")
  void memberDetailCountsActiveBlocks() throws Exception {
    BlockFixture.active(jdbc, aId, bId, adminId);
    BlockFixture.released(jdbc, aId, cId, adminId);

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", aId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(aId))
        .andExpect(jsonPath("$.activity.activeBlockCount").value(1));

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", bId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(bId))
        .andExpect(jsonPath("$.activity.activeBlockCount").value(1));
  }

  @Test
  @DisplayName(
      "[RPT-05] 회원이 low로 걸린 활성 차단과 high로 걸린 활성 차단이 하나씩 있고 해제된 차단은 세지 않아 관리자 회원 상세의 activeBlockCount는 2다")
  void memberDetailCountsLowHighAndIgnoresReleased() throws Exception {
    BlockFixture.active(jdbc, aId, bId, adminId);
    BlockFixture.active(jdbc, bId, cId, adminId);
    BlockFixture.released(jdbc, bId, dId, adminId);

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", bId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.activeBlockCount").value(2));
  }

  private long report(long reporterId, long targetId, String reasonType, LocalDateTime createdAt) {
    return ReportFixture.insert(jdbc, reporterId, targetId, reasonType, null, null, createdAt);
  }

  private static LocalDateTime at(int year, int month, int day) {
    return LocalDateTime.of(year, month, day, 9, 0);
  }

  private static String commentBody(String comment) {
    return "{\"comment\":\"%s\"}".formatted(comment);
  }

  private ResultActions process(MockHttpSession session, long id, String action, String body)
      throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/reports/{id}/" + action, id))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private String statusOf(long id) {
    return jdbc.queryForObject("SELECT status FROM report WHERE id = ?", String.class, id);
  }

  private Map<String, Object> reportRow(long id) {
    return jdbc.queryForMap("SELECT * FROM report WHERE id = ?", id);
  }

  private int blockCount() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM member_block", Integer.class);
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
