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
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReportBlindApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final LocalDateTime CREATED = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 20);
  private static final String UNSELECTABLE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";
  private static final String CONTENT = "부적절한 글이라 신고합니다.";
  private static final String BLINDED_MESSAGE =
      "\"사과 수확 일손\" 공고에 신고가 접수되어 관리자가 검토하고 있습니다. 검토하는 동안 검색에 나오지 않습니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private final List<Long> reporterIds = new ArrayList<>();
  private final List<MockHttpSession> reporters = new ArrayList<>();
  private MockHttpSession poster;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    poster = login("poster@farm.com");
    for (int i = 0; i < 3; i++) {
      String email = "reporter" + i + "@farm.com";
      reporterIds.add(MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE"));
      reporters.add(login(email));
    }
  }

  @Test
  @DisplayName(
      "[RPT-08] OPEN 공고에 서로 다른 신고자 2명의 RECEIVED 글 신고가 있을 때 세 번째 신고자가 글 신고하면 201이고 blinded_at이 접수 시각이며 구인자에게 JOB_BLINDED 알림이 1건 생긴다")
  void thirdReportBlindsJob() throws Exception {
    long jobId = job("OPEN");
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isEqualTo(NOW_KST);
    assertThat(
            jdbc.queryForList(
                "SELECT message FROM notification WHERE member_id = ? AND type = 'JOB_BLINDED'"
                    + " AND job_post_id = ?",
                String.class,
                posterId,
                jobId))
        .containsExactly(BLINDED_MESSAGE);
  }

  @Test
  @DisplayName("[RPT-08] 신고자 1명의 글 신고가 있을 때 두 번째 신고자가 글 신고하면 blinded_at은 NULL이고 알림이 없다")
  void secondReportDoesNotBlind() throws Exception {
    long jobId = job("OPEN");
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(1), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isNull();
    assertThat(notificationCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[RPT-08] 글 신고 2건 중 1건을 관리자가 기각하면 세 번째 신고자가 신고해도 RECEIVED가 2건이라 가려지지 않는다")
  void dismissedReportIsNotCounted() throws Exception {
    long jobId = job("OPEN");
    long admin = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insertProcessed(
        jdbc, reporterIds.get(1), posterId, "DISMISSED", admin, CREATED, CREATED);
    jdbc.update(
        "UPDATE report SET job_post_id = ? WHERE reporter_id = ?", jobId, reporterIds.get(1));

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isNull();
  }

  @Test
  @DisplayName("[RPT-08] 글 신고 2건과 구인자가 자기 공고로 작업자를 신고한 거래 신고 1건이 있으면 거래 신고는 세지 않아 가려지지 않는다")
  void tradeReportIsNotCounted() throws Exception {
    long jobId = job("OPEN");
    long worker = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, jobId, worker, "APPLIED");
    ReportFixture.insert(jdbc, posterId, worker, "ABUSE", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(1), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isNull();
  }

  @Test
  @DisplayName(
      "[RPT-08] 이미 가려진 공고에 진행 중 지원이 있는 작업자가 글 신고하면 201이고 blinded_at은 처음 값 그대로이며 알림이 늘지 않는다")
  void alreadyBlindedKeepsFirstValue() throws Exception {
    long jobId = job("OPEN");
    LocalDateTime first = LocalDateTime.of(2031, 3, 30, 10, 0, 0);
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", first, jobId);
    ApplicationFixture.insert(jdbc, jobId, reporterIds.get(2), "APPLIED");
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isEqualTo(first);
    assertThat(notificationCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[RPT-08] 가입한 지 7일이 안 되고 완료한 근무가 없는 신고자 3명의 글 신고로는 가려지지 않는다")
  void newReportersDoNotBlind() throws Exception {
    long jobId = job("OPEN");
    reporterIds.forEach(id -> joinedAt(id, NOW_KST.minusDays(7).plusSeconds(1)));
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isNull();
    assertThat(notificationCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[RPT-08] 접수 시각에서 꼭 7일 전에 가입한 신고자 3명의 글 신고로는 가려진다")
  void reportersJoinedSevenDaysAgoBlind() throws Exception {
    long jobId = job("OPEN");
    reporterIds.forEach(id -> joinedAt(id, NOW_KST.minusDays(7)));
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[RPT-08] 가입한 지 7일이 안 됐어도 작업자나 구인자로 완료한 근무가 있는 신고자 3명의 글 신고로는 가려진다")
  void newReportersWithCompletedWorkBlind() throws Exception {
    long jobId = job("OPEN");
    reporterIds.forEach(id -> joinedAt(id, NOW_KST.minusDays(1)));
    long other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long otherJob = JobFixture.insert(jdbc, other, "COMPLETED", CREATED, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, otherJob, reporterIds.get(0), "COMPLETED");
    ApplicationFixture.insert(jdbc, otherJob, reporterIds.get(1), "COMPLETED");
    long ownJob =
        JobFixture.insert(jdbc, reporterIds.get(2), "COMPLETED", CREATED, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, ownJob, other, "COMPLETED");
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[RPT-08] 가입한 지 7일이 안 된 신고자의 COMPLETED 공고에 COMPLETED 지원이 없으면 완료한 근무로 보지 않아 가려지지 않는다")
  void completedPostWithoutCompletedApplicationIsNotCompletedWork() throws Exception {
    long jobId = job("OPEN");
    long other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long otherJob = JobFixture.insert(jdbc, other, "COMPLETED", CREATED, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, otherJob, reporterIds.get(0), "COMPLETED");
    ApplicationFixture.insert(jdbc, otherJob, reporterIds.get(1), "COMPLETED");
    long ownJob =
        JobFixture.insert(jdbc, reporterIds.get(2), "COMPLETED", CREATED, List.of(WORK_DATE));
    ApplicationFixture.insert(jdbc, ownJob, other, "NO_SHOW");
    reporterIds.forEach(id -> joinedAt(id, NOW_KST.minusDays(1)));
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isNull();
  }

  @Test
  @DisplayName("[RPT-09] 다시 보이게 한 공고는 그 뒤에 처음 신고한 신고자 3명의 글 신고로 다시 가려진다")
  void clearedJobIsBlindedByNewReporters() throws Exception {
    long jobId = job("OPEN");
    LocalDateTime cleared = LocalDateTime.of(2031, 3, 20, 9, 0);
    jdbc.update("UPDATE job_post SET blind_cleared_at = ? WHERE id = ?", cleared, jobId);
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(
        jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, cleared.plusSeconds(1));
    ReportFixture.insert(
        jdbc, reporterIds.get(2), posterId, "FAKE_POST", jobId, null, cleared.plusDays(1));
    MockHttpSession third = newReporter("reporter3@farm.com");

    report(third, jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[RPT-09] 다시 보이게 하기 전에 글 신고했던 신고자는 기각된 뒤 다시 신고해도 새 신고자로 세지 않는다")
  void earlierReporterIsNotCountedAfterClear() throws Exception {
    long jobId = job("OPEN");
    long admin = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    LocalDateTime cleared = LocalDateTime.of(2031, 3, 20, 9, 0);
    jdbc.update("UPDATE job_post SET blind_cleared_at = ? WHERE id = ?", cleared, jobId);
    ReportFixture.insertProcessed(
        jdbc, reporterIds.get(0), posterId, "DISMISSED", admin, CREATED, CREATED);
    jdbc.update(
        "UPDATE report SET job_post_id = ? WHERE reporter_id = ?", jobId, reporterIds.get(0));
    ReportFixture.insert(
        jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, cleared.plusDays(1));
    ReportFixture.insert(
        jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, cleared.plusDays(1));

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isNull();
  }

  @Test
  @DisplayName("[RPT-09] 다시 보이게 한 공고에서 그 전에 낸 글 신고 2건은 세지 않아 세 번째 글 신고로 가려지지 않는다")
  void clearedJobIsNotBlindedAgain() throws Exception {
    long jobId = job("OPEN");
    jdbc.update("UPDATE job_post SET blind_cleared_at = ? WHERE id = ?", CREATED, jobId);
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isNull();
    assertThat(notificationCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[RPT-08] CLOSED 공고는 글 신고가 기준에 이르면 가려진다")
  void closedJobIsBlinded() throws Exception {
    long jobId = job("CLOSED");
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[RPT-08] COMPLETED 공고는 글 신고가 기준에 이르러도 가려지지 않는다")
  void completedJobIsNotBlinded() throws Exception {
    long jobId = job("COMPLETED");
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);

    report(reporters.get(2), jobId).andExpect(status().isCreated());

    assertThat(blindedAt(jobId)).isNull();
    assertThat(notificationCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[RPT-01] 가려진 공고를 조회할 수 없는 회원이 글 신고하면 400 INVALID_INPUT(field jobPostId)이다")
  void blindedJobIsNotReportableByStranger() throws Exception {
    long jobId = job("OPEN");
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", CREATED, jobId);

    report(reporters.get(0), jobId)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("jobPostId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @Test
  @DisplayName("[NOT-02] JOB_BLINDED 알림이 있으면 구인자의 알림 목록은 SCREENS 문구와 jobPostId를 돌려주고 신고자에게는 알림이 없다")
  void blindedNotificationIsListedForPosterOnly() throws Exception {
    long jobId = job("OPEN");
    ReportFixture.insert(jdbc, reporterIds.get(0), posterId, "FAKE_POST", jobId, null, CREATED);
    ReportFixture.insert(jdbc, reporterIds.get(1), posterId, "FAKE_POST", jobId, null, CREATED);
    report(reporters.get(2), jobId).andExpect(status().isCreated());

    mockMvc
        .perform(get("/api/notifications").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].type").value("JOB_BLINDED"))
        .andExpect(jsonPath("$.content[0].message").value(BLINDED_MESSAGE))
        .andExpect(jsonPath("$.content[0].jobPostId").value(jobId));
    mockMvc
        .perform(get("/api/notifications").session(reporters.get(2)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
  }

  private long job(String status) {
    return JobFixture.insert(jdbc, posterId, status, CREATED, List.of(WORK_DATE));
  }

  private void joinedAt(long memberId, LocalDateTime joinedAt) {
    jdbc.update("UPDATE member SET created_at = ? WHERE id = ?", joinedAt, memberId);
  }

  private MockHttpSession newReporter(String email) throws Exception {
    MemberFixture.insert(jdbc, encoder, email, "USER", "ACTIVE");
    return login(email);
  }

  private LocalDateTime blindedAt(long jobId) {
    return jdbc.queryForObject(
        "SELECT blinded_at FROM job_post WHERE id = ?", LocalDateTime.class, jobId);
  }

  private int notificationCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE member_id = ?", Integer.class, memberId);
  }

  private ResultActions report(MockHttpSession session, long jobId) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/reports"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"targetId\":%d,\"reasonType\":\"FAKE_POST\",\"content\":\"%s\",\"jobPostId\":%d}"
                    .formatted(posterId, CONTENT, jobId)));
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
