package com.farmlink.report;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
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

@Transactional
class ReportPostApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime CREATED = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final String CONTENT = "부적절한 글이라 신고합니다.";
  private static final String REASON = "허위 내용이 확인되었습니다.";
  private static final long MISSING_ID = 999_999L;
  private static final String UNSELECTABLE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long reporterId;
  private long otherId;
  private long adminId;
  private MockHttpSession reporter;
  private MockHttpSession poster;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    reporterId = MemberFixture.insert(jdbc, encoder, "reporter@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    reporter = login("reporter@farm.com");
    poster = login("poster@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[RPT-01] 지원 이력이 없는 USER가 OPEN 공고의 구인자를 jobPostId로 신고하면 201 RECEIVED이고 jobPostId·jobTitle이 있다")
  void reportsJobWithoutDealing() throws Exception {
    long jobId = openJob();

    report(reporter, posterId, "FAKE_POST", jobId, null, null)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("RECEIVED"))
        .andExpect(jsonPath("$.jobPostId").value(jobId))
        .andExpect(jsonPath("$.jobTitle").value("사과 수확 일손"))
        .andExpect(jsonPath("$.seekerPostId").doesNotExist());
  }

  @Test
  @DisplayName(
      "[RPT-01] HIDDEN 공고의 구인자를 다른 회원이 jobPostId로 신고하면 400 INVALID_INPUT(field jobPostId)이고 신고 행이 없다")
  void hiddenJobIsInvalidInput() throws Exception {
    long jobId = JobFixture.insert(jdbc, posterId, "HIDDEN");

    report(reporter, posterId, "FAKE_POST", jobId, null, null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("jobPostId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));

    assertThat(reportCount()).isZero();
  }

  @Test
  @DisplayName(
      "[RPT-01] 정지된 구인자의 공고를 신고하면 400 INVALID_INPUT(field jobPostId)이고 같은 구인자를 글 없이 신고하면 201이다")
  void suspendedPosterJobIsInvalidInput() throws Exception {
    long jobId = openJob();
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    report(reporter, posterId, "FAKE_POST", jobId, null, null)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("jobPostId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
    report(reporter, posterId, "FAKE_POST", null, null, null).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[RPT-01] 차단 관계가 아닌 OPEN 공고를 지원 이력이 있는 작업자도 없는 회원도 jobPostId로 신고하면 201이다")
  void applicantAndStrangerCanReportJob() throws Exception {
    long jobId = openJob();
    ApplicationFixture.insert(jdbc, jobId, reporterId, "APPLIED");
    MockHttpSession stranger = login("other@farm.com");

    report(reporter, posterId, "FAKE_POST", jobId, null, null).andExpect(status().isCreated());
    report(stranger, posterId, "FAKE_POST", jobId, null, null).andExpect(status().isCreated());
  }

  @Test
  @DisplayName(
      "[RPT-01] 구인자가 자기 공고에 지원한 작업자를 jobPostId로 신고하면 이력이 있을 때 201이고 이력이 없으면 403 FORBIDDEN이다")
  void posterReportsWorkerKeepsDealingRule() throws Exception {
    long withoutHistory = openJob();
    long withHistory = openJob();
    ApplicationFixture.insert(jdbc, withHistory, reporterId, "APPLIED");

    report(poster, reporterId, "ABUSE", withoutHistory, null, null)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    report(poster, reporterId, "ABUSE", withHistory, null, null).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[RPT-01] 공고의 구인자도 신고 대상도 아닌 회원을 jobPostId로 신고하면 403 FORBIDDEN이다")
  void targetNotPosterIsForbidden() throws Exception {
    long jobId = openJob();

    report(reporter, otherId, "FAKE_POST", jobId, null, null)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName(
      "[RPT-01] OPEN 구직 글의 작성자를 다른 회원이 seekerPostId로 신고하면 201이고 seekerPostId·seekerPostTitle이 있으며 job_post_id는 null이다")
  void reportsSeekerPost() throws Exception {
    long seekerPostId = seekerPost("OPEN");

    report(reporter, posterId, "BAD_POST", null, null, seekerPostId)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.seekerPostId").value(seekerPostId))
        .andExpect(jsonPath("$.seekerPostTitle").value("주말 사과 수확 가능해요"))
        .andExpect(jsonPath("$.jobPostId").doesNotExist());

    assertThat(
            jdbc.queryForObject(
                "SELECT job_post_id FROM report WHERE seeker_post_id = ?",
                Long.class,
                seekerPostId))
        .isNull();
  }

  @Test
  @DisplayName("[RPT-01] seekerPostId의 작성자가 targetId가 아니면 400 INVALID_INPUT(field seekerPostId)이다")
  void authorMismatchIsInvalidInput() throws Exception {
    long seekerPostId = seekerPost("OPEN");

    report(reporter, otherId, "BAD_POST", null, null, seekerPostId)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("seekerPostId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"MISSING", "HIDDEN", "CLOSED", "SUSPENDED_AUTHOR", "WITHDRAWN_AUTHOR", "BLOCKED"})
  @DisplayName(
      "[RPT-01] 없는·HIDDEN·CLOSED 구직 글, 정지·탈퇴 작성자의 글, 활성 차단 관계의 글을 신고하면 400 INVALID_INPUT(field seekerPostId)이다")
  void unviewableSeekerPostIsInvalidInput(String kind) throws Exception {
    long seekerPostId =
        switch (kind) {
          case "MISSING" -> MISSING_ID;
          case "HIDDEN", "CLOSED" -> seekerPost(kind);
          default -> seekerPost("OPEN");
        };
    switch (kind) {
      case "SUSPENDED_AUTHOR" ->
          jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);
      case "WITHDRAWN_AUTHOR" ->
          jdbc.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", posterId);
      case "BLOCKED" -> BlockFixture.active(jdbc, posterId, reporterId, adminId);
      default -> {}
    }

    report(reporter, posterId, "BAD_POST", null, null, seekerPostId)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("seekerPostId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));

    assertThat(reportCount()).isZero();
  }

  @Test
  @DisplayName(
      "[RPT-01] seekerPostId와 jobPostId, seekerPostId와 applicationId를 함께 주면 400 INVALID_INPUT(field seekerPostId)이다")
  void seekerPostExcludesJobAndApplication() throws Exception {
    long seekerPostId = seekerPost("OPEN");
    long jobId = openJob();
    long applicationId = ApplicationFixture.insert(jdbc, jobId, reporterId, "APPLIED");

    report(reporter, posterId, "BAD_POST", jobId, null, seekerPostId)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("seekerPostId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
    report(reporter, posterId, "BAD_POST", null, applicationId, seekerPostId)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("seekerPostId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @Test
  @DisplayName(
      "[RPT-02] 자기 구직 글의 seekerPostId와 targetId=본인으로 신고하면 400 INVALID_INPUT(field targetId)이다")
  void ownSeekerPostIsInvalidTarget() throws Exception {
    long seekerPostId = seekerPost("OPEN");

    report(poster, posterId, "BAD_POST", null, null, seekerPostId)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("targetId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @Test
  @DisplayName("[RPT-02] 공고 신고로 받은 RECEIVED 신고가 같은 대상에 있으면 구직 글 신고는 409 DUPLICATE다")
  void jobReportThenSeekerPostReportIsDuplicate() throws Exception {
    long jobId = openJob();
    long seekerPostId = seekerPost("OPEN");
    report(reporter, posterId, "FAKE_POST", jobId, null, null).andExpect(status().isCreated());

    report(reporter, posterId, "BAD_POST", null, null, seekerPostId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"));
  }

  @Test
  @DisplayName(
      "[RPT-01] 사유 유형 BAD_POST로 신고하면 201이고 reasonName은 부적절한 글이며 사유 코드 목록에서 BAD_POST가 ETC 앞에 있다")
  void badPostReason() throws Exception {
    report(reporter, posterId, "BAD_POST", null, null, null)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.reasonName").value("부적절한 글"));

    mockMvc
        .perform(get("/api/codes/REPORT_REASON").session(reporter))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.code=='BAD_POST')].sortOrder").value(5))
        .andExpect(jsonPath("$[?(@.code=='ETC')].sortOrder").value(6));
  }

  @Test
  @DisplayName("[RPT-03] 글 신고 뒤 신고자가 GET /api/reports/mine을 부르면 항목에 글 제목이 있고 신고자 필드는 없다")
  void mineShowsPostTitle() throws Exception {
    long seekerPostId = seekerPost("OPEN");
    ReportFixture.insertForSeekerPost(jdbc, reporterId, posterId, seekerPostId, CREATED);

    mockMvc
        .perform(get("/api/reports/mine").session(reporter))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].seekerPostId").value(seekerPostId))
        .andExpect(jsonPath("$.content[0].seekerPostTitle").value("주말 사과 수확 가능해요"))
        .andExpect(jsonPath("$.content[0].reporter").doesNotExist())
        .andExpect(jsonPath("$.content[0].reporterId").doesNotExist());
  }

  @Test
  @DisplayName(
      "[RPT-04] 공고 신고의 관리자 상세에는 jobPostId·jobTitle·postStatus OPEN·postLastWorkDate가 있고 구직 글 신고면 seekerPostId·seekerPostTitle·postStatus가 있으며 postLastWorkDate는 null이다")
  void adminDetailShowsPost() throws Exception {
    long jobId = openJob();
    long jobReport =
        ReportFixture.insert(jdbc, reporterId, posterId, "FAKE_POST", jobId, null, CREATED);
    long seekerPostId = seekerPost("OPEN");
    long seekerReport =
        ReportFixture.insertForSeekerPost(jdbc, otherId, posterId, seekerPostId, CREATED);

    detail(jobReport)
        .andExpect(jsonPath("$.jobPostId").value(jobId))
        .andExpect(jsonPath("$.jobTitle").value("사과 수확 일손"))
        .andExpect(jsonPath("$.postStatus").value("OPEN"))
        .andExpect(jsonPath("$.postLastWorkDate").value("2031-04-01"));
    detail(seekerReport)
        .andExpect(jsonPath("$.seekerPostId").value(seekerPostId))
        .andExpect(jsonPath("$.seekerPostTitle").value("주말 사과 수확 가능해요"))
        .andExpect(jsonPath("$.postStatus").value("OPEN"))
        .andExpect(jsonPath("$.postLastWorkDate").doesNotExist());
  }

  @Test
  @DisplayName(
      "[RPT-04] 공고 작성자 신고, 구직 글 작성자 신고, 구인자가 자기 공고로 작업자를 낸 거래 신고를 관리자가 상세 조회하면 postOwnedByTarget이 각각 true, true, false다")
  void adminDetailShowsPostOwnedByTarget() throws Exception {
    long jobId = openJob();
    long jobReport =
        ReportFixture.insert(jdbc, reporterId, posterId, "FAKE_POST", jobId, null, CREATED);
    long seekerPostId = seekerPost("OPEN");
    long seekerReport =
        ReportFixture.insertForSeekerPost(jdbc, otherId, posterId, seekerPostId, CREATED);
    long dealingReport =
        ReportFixture.insert(jdbc, posterId, reporterId, "ABUSE", jobId, null, CREATED);

    detail(jobReport).andExpect(jsonPath("$.postOwnedByTarget").value(true));
    detail(seekerReport).andExpect(jsonPath("$.postOwnedByTarget").value(true));
    detail(dealingReport).andExpect(jsonPath("$.postOwnedByTarget").value(false));
  }

  @Test
  @DisplayName("[RPT-04] 내려진 공고나 구직 글의 신고를 관리자가 상세 조회하면 postStatus HIDDEN이고 postHiddenReason이 있다")
  void adminDetailShowsHiddenReason() throws Exception {
    long jobId = JobFixture.insert(jdbc, posterId, "HIDDEN");
    long jobReport =
        ReportFixture.insert(jdbc, reporterId, posterId, "FAKE_POST", jobId, null, CREATED);
    long seekerPostId = seekerPost("OPEN");
    long seekerReport =
        ReportFixture.insertForSeekerPost(jdbc, otherId, posterId, seekerPostId, CREATED);
    hideSeekerPost(seekerPostId).andExpect(status().isOk());

    detail(jobReport)
        .andExpect(jsonPath("$.postStatus").value("HIDDEN"))
        .andExpect(jsonPath("$.postHiddenReason").value("사진이 부족합니다."));
    detail(seekerReport)
        .andExpect(jsonPath("$.postStatus").value("HIDDEN"))
        .andExpect(jsonPath("$.postHiddenReason").value(REASON));
  }

  @Test
  @DisplayName(
      "[RPT-04] RECEIVED 공고 신고의 공고를 관리자가 hide API로 내리면 신고는 RECEIVED 그대로이고 상세의 postStatus가 HIDDEN이며 이어서 accept하면 차단이 생긴다")
  void hideJobKeepsReportReceived() throws Exception {
    long jobId = openJob();
    long reportId =
        ReportFixture.insert(jdbc, reporterId, posterId, "FAKE_POST", jobId, null, CREATED);

    mockMvc
        .perform(
            withToken(post("/api/admin/jobs/{id}/hide", jobId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"%s\"}".formatted(REASON)))
        .andExpect(status().isOk());

    detail(reportId)
        .andExpect(jsonPath("$.status").value("RECEIVED"))
        .andExpect(jsonPath("$.postStatus").value("HIDDEN"));
    process(reportId, "accept").andExpect(status().isOk());
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_block WHERE released_at IS NULL", Integer.class))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[RPT-04] RECEIVED 구직 글 신고의 글을 내린 뒤 dismiss하면 신고는 DISMISSED이고 글은 HIDDEN 그대로다")
  void dismissKeepsPostHidden() throws Exception {
    long seekerPostId = seekerPost("OPEN");
    long reportId =
        ReportFixture.insertForSeekerPost(jdbc, reporterId, posterId, seekerPostId, CREATED);
    hideSeekerPost(seekerPostId).andExpect(status().isOk());

    process(reportId, "dismiss")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DISMISSED"))
        .andExpect(jsonPath("$.postStatus").value("HIDDEN"));
  }

  @Test
  @DisplayName("[RPT-04] 글 신고를 accept하면 두 회원 사이에 활성 차단이 생기고 글의 상태는 바뀌지 않는다")
  void acceptKeepsPostStatus() throws Exception {
    long seekerPostId = seekerPost("OPEN");
    long reportId =
        ReportFixture.insertForSeekerPost(jdbc, reporterId, posterId, seekerPostId, CREATED);

    process(reportId, "accept")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.postStatus").value("OPEN"));

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_block WHERE released_at IS NULL"
                    + " AND member_low_id = ? AND member_high_id = ?",
                Integer.class,
                Math.min(posterId, reporterId),
                Math.max(posterId, reporterId)))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM seeker_post WHERE id = ?", String.class, seekerPostId))
        .isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[RPT-01] 구직 글을 가리키는 report가 있어도 구직 글을 내리거나 마감하면 정상이고 report 행은 그대로다")
  void seekerPostHideAndCloseKeepReport() throws Exception {
    long hidden = seekerPost("OPEN");
    long closed =
        SeekerPostFixture.insert(
            jdbc, otherId, "OPEN", CREATED, List.of(TODAY.plusDays(5), TODAY.plusDays(6)));
    ReportFixture.insertForSeekerPost(jdbc, reporterId, posterId, hidden, CREATED);
    ReportFixture.insertForSeekerPost(jdbc, reporterId, otherId, closed, CREATED);

    hideSeekerPost(hidden).andExpect(status().isOk());
    mockMvc
        .perform(
            withToken(post("/api/seeker-posts/{id}/close", closed))
                .session(login("other@farm.com")))
        .andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM report", Integer.class)).isEqualTo(2);
  }

  @Test
  @DisplayName("[RPT-01] ADMIN이 글 신고를 호출하면 403 FORBIDDEN이고 비로그인이면 401 UNAUTHORIZED다")
  void adminAndAnonymousCannotReportPost() throws Exception {
    long seekerPostId = seekerPost("OPEN");

    report(admin, posterId, "BAD_POST", null, null, seekerPostId)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(
            withToken(post("/api/reports"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(posterId, "BAD_POST", null, null, seekerPostId)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private long openJob() {
    return JobFixture.insert(jdbc, posterId, "OPEN");
  }

  private long seekerPost(String status) {
    long id =
        SeekerPostFixture.insert(
            jdbc, posterId, status, CREATED, List.of(TODAY.plusDays(5), TODAY.plusDays(6)));
    return id;
  }

  private int reportCount() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM report", Integer.class);
  }

  private ResultActions detail(long reportId) throws Exception {
    return mockMvc
        .perform(get("/api/admin/reports/{id}", reportId).session(admin))
        .andExpect(status().isOk());
  }

  private ResultActions process(long reportId, String action) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/reports/{id}/" + action, reportId))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"comment\":\"확인했습니다.\"}"));
  }

  private ResultActions hideSeekerPost(long seekerPostId) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/seeker-posts/{id}/hide", seekerPostId))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"%s\"}".formatted(REASON)));
  }

  private ResultActions report(
      MockHttpSession session,
      long targetId,
      String reasonType,
      Long jobPostId,
      Long applicationId,
      Long seekerPostId)
      throws Exception {
    return mockMvc.perform(
        withToken(post("/api/reports"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body(targetId, reasonType, jobPostId, applicationId, seekerPostId)));
  }

  private static String body(
      long targetId, String reasonType, Long jobPostId, Long applicationId, Long seekerPostId) {
    return """
    {"targetId":%d,"reasonType":"%s","content":"%s","jobPostId":%s,"applicationId":%s,"seekerPostId":%s}
    """
        .formatted(targetId, reasonType, CONTENT, jobPostId, applicationId, seekerPostId);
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
