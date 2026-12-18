package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
class ApplicationResponseDeadlineApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String REASON_BODY = "{\"reason\":\"일정이 맞지 않습니다.\"}";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired ApplicationService service;
  @Autowired MemberAdminService memberAdminService;
  @Autowired ReportService reportService;

  private long posterId;
  private long workerId;
  private long otherWorkerId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession worker;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    otherWorkerId = MemberFixture.insert(jdbc, encoder, "worker2@farm.com", "USER", "ACTIVE");
    poster = login("poster@farm.com");
    worker = login("worker@farm.com");
  }

  @Test
  @DisplayName("[APP-07] 작업자가 응답 기한으로 취소된 뒤 같은 OPEN 공고(오늘 < 첫 작업일)에 다시 지원하면 201이다")
  void canReapplyAfterExpiry() throws Exception {
    long jobId = job("OPEN", today.plusDays(3));
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", appliedDaysAgo(3));
    service.expireUnanswered(service.findExpireTargets(today));

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", jobId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, jobId))
                .session(worker))
        .andExpect(status().isCreated());
  }

  @Test
  @DisplayName(
      "[APP-07] 응답 기한이 첫 작업일보다 이른 날짜이고 그 다음 날(배치 전, 오늘 < 첫 작업일)인 APPLIED 지원은 구인자가 수락하면 200 ACCEPTED이고 거절해도 200 REJECTED다")
  void acceptAndRejectAfterDeadlineBeforeBatch() throws Exception {
    long jobId = job("OPEN", today.plusDays(3));
    long toAccept = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", appliedDaysAgo(4));
    long toReject =
        ApplicationFixture.insert(jdbc, jobId, otherWorkerId, "APPLIED", appliedDaysAgo(4));

    act("accept", toAccept, null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));
    act("reject", toReject, REASON_BODY)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"));
  }

  @Test
  @DisplayName(
      "[APP-07] 응답 기한 = 첫 작업일인 APPLIED 지원은 기한 날짜(= 첫 작업일)에 수락하면 409 INVALID_STATE이고 그 전날에는 200이며 거절은 기한 날짜까지 200이다")
  void deadlineEqualsFirstWorkDate() throws Exception {
    long onDeadline = job("OPEN", today);
    long beforeDeadline = job("OPEN", today.plusDays(1));
    long rejectOnDeadline = job("OPEN", today);
    long accept =
        ApplicationFixture.insert(jdbc, onDeadline, workerId, "APPLIED", appliedDaysAgo(2));
    long early =
        ApplicationFixture.insert(jdbc, beforeDeadline, workerId, "APPLIED", appliedDaysAgo(2));
    long reject =
        ApplicationFixture.insert(jdbc, rejectOnDeadline, workerId, "APPLIED", appliedDaysAgo(2));

    act("accept", accept, null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    act("accept", early, null).andExpect(status().isOk());
    act("reject", reject, REASON_BODY).andExpect(status().isOk());
  }

  @Test
  @DisplayName(
      "[APP-07] 지원일 + 3일이 첫 작업일보다 이른 APPLIED 지원은 작업자와 구인자가 조회하면 둘 다 responseDeadline이 지원일 + 3일이고 첫 작업일이 더 이르면 첫 작업일이다. ACCEPTED·CANCELED 지원과 고른 날짜 중 하나만 가득 찬 대기 지원은 null이다")
  void responseDeadlineIsSameForBothParties() throws Exception {
    MockHttpSession worker2 = login("worker2@farm.com");
    long farJob = job("OPEN", today.plusDays(10));
    long nearJob = job("OPEN", today.plusDays(1));
    long fullJob = job("OPEN", today.plusDays(10));
    JobFixture.fill(jdbc, fullJob);
    long partialJob =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(today.plusDays(10), today.plusDays(11)));
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        partialJob,
        today.plusDays(10));
    long byApplied =
        ApplicationFixture.insert(jdbc, farJob, workerId, "APPLIED", appliedDaysAgo(1));
    long byFirstWork =
        ApplicationFixture.insert(jdbc, nearJob, workerId, "APPLIED", appliedDaysAgo(1));
    long accepted = ApplicationFixture.insert(jdbc, farJob, otherWorkerId, "ACCEPTED");
    long canceled = ApplicationFixture.insert(jdbc, nearJob, otherWorkerId, "CANCELED");
    long waiting = ApplicationFixture.insert(jdbc, fullJob, workerId, "APPLIED", appliedDaysAgo(1));
    long partiallyFull =
        ApplicationFixture.insert(jdbc, partialJob, workerId, "APPLIED", appliedDaysAgo(1));
    long onlyFreeDate =
        ApplicationFixture.insert(
            jdbc,
            partialJob,
            otherWorkerId,
            "APPLIED",
            appliedDaysAgo(1),
            List.of(today.plusDays(11)));

    String twoDays = today.plusDays(2).toString();
    String tomorrow = today.plusDays(1).toString();
    for (MockHttpSession owner : List.of(worker, poster)) {
      fetch(byApplied, owner).andExpect(jsonPath("$.responseDeadline").value(twoDays));
      fetch(byFirstWork, owner).andExpect(jsonPath("$.responseDeadline").value(tomorrow));
      fetch(waiting, owner).andExpect(jsonPath("$.responseDeadline").doesNotExist());
      fetch(partiallyFull, owner).andExpect(jsonPath("$.responseDeadline").doesNotExist());
    }
    for (MockHttpSession owner : List.of(worker2, poster)) {
      fetch(accepted, owner).andExpect(jsonPath("$.responseDeadline").doesNotExist());
      fetch(canceled, owner).andExpect(jsonPath("$.responseDeadline").doesNotExist());
      fetch(onlyFreeDate, owner).andExpect(jsonPath("$.responseDeadline").value(twoDays));
    }
    mockMvc
        .perform(get("/api/applications/mine").session(worker))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[?(@.id == %d)].responseDeadline".formatted(byApplied))
                .value(twoDays))
        .andExpect(
            jsonPath("$.content[?(@.id == %d)].responseDeadline".formatted(partiallyFull))
                .value(org.hamcrest.Matchers.contains((Object) null)));
    mockMvc
        .perform(get("/api/jobs/{id}/applications", partialJob).session(poster))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[?(@.id == %d)].responseDeadline".formatted(onlyFreeDate))
                .value(twoDays))
        .andExpect(
            jsonPath("$.content[?(@.id == %d)].responseDeadline".formatted(partiallyFull))
                .value(org.hamcrest.Matchers.contains((Object) null)));
  }

  @Test
  @DisplayName(
      "[NOT-02] 응답 기한 취소를 하면 작업자가 GET /api/notifications에서 APPLICATION_EXPIRED와 공고 제목이 든 문구를 받고 정지·탈퇴 같은 SYSTEM 취소는 알림이 없다")
  void expiredNotificationIsListed() throws Exception {
    long jobId = job("OPEN", today.plusDays(3));
    long otherJob = job("OPEN", today.plusDays(3));
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", appliedDaysAgo(3));
    ApplicationFixture.insert(jdbc, otherJob, otherWorkerId, "APPLIED", appliedDaysAgo(1));
    service.cancelAppliedOfWorker(otherWorkerId);
    long suspendedId = MemberFixture.insert(jdbc, encoder, "worker3@farm.com", "USER", "ACTIVE");
    long reporterId = MemberFixture.insert(jdbc, encoder, "worker4@farm.com", "USER", "ACTIVE");
    long adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    long suspendedApplication =
        ApplicationFixture.insert(jdbc, otherJob, suspendedId, "APPLIED", appliedDaysAgo(1));
    long blockedApplication =
        ApplicationFixture.insert(jdbc, otherJob, reporterId, "APPLIED", appliedDaysAgo(1));
    memberAdminService.suspend(suspendedId, new ReasonRequest("정지 사유입니다."), adminId);
    reportService.accept(
        ReportFixture.insert(jdbc, reporterId, posterId, appliedDaysAgo(1)),
        new ProcessRequest("신고 내용이 일치해 승인합니다."),
        adminId);
    service.expireUnanswered(service.findExpireTargets(today));

    mockMvc
        .perform(get("/api/notifications").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].type").value("APPLICATION_EXPIRED"))
        .andExpect(
            jsonPath("$.content[0].message").value("\"사과 수확 일손\" 공고 지원이 구인자의 답이 없어 자동으로 취소되었습니다."));
    mockMvc
        .perform(get("/api/notifications").session(login("worker2@farm.com")))
        .andExpect(jsonPath("$.content.length()").value(0));
    for (long id : List.of(suspendedApplication, blockedApplication)) {
      org.assertj.core.api.Assertions.assertThat(
              jdbc.queryForMap("SELECT status, canceled_by FROM job_application WHERE id = ?", id))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM");
    }
    org.assertj.core.api.Assertions.assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id IN (?, ?, ?)",
                Integer.class,
                otherWorkerId,
                suspendedId,
                reporterId))
        .isZero();
  }

  private LocalDateTime appliedDaysAgo(int days) {
    return today.minusDays(days).atTime(9, 0);
  }

  private long job(String status, LocalDate firstWorkDate) {
    return JobFixture.insert(
        jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(firstWorkDate));
  }

  private ResultActions fetch(long applicationId, MockHttpSession session) throws Exception {
    return mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(session))
        .andExpect(status().isOk());
  }

  private ResultActions act(String action, long applicationId, String body) throws Exception {
    var request =
        withToken(post("/api/applications/{id}/" + action, applicationId)).session(poster);
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    return mockMvc.perform(request);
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
