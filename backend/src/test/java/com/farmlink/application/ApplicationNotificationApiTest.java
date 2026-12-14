package com.farmlink.application;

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
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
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
class ApplicationNotificationApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String TITLE = "사과 수확 일손";
  private static final String REASON_BODY = "{\"reason\":\"일정이 바뀌었습니다.\"}";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private long worker2Id;
  private long worker3Id;
  private long worker4Id;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession worker;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    worker2Id = MemberFixture.insert(jdbc, encoder, "worker2@farm.com", "USER", "ACTIVE");
    worker3Id = MemberFixture.insert(jdbc, encoder, "worker3@farm.com", "USER", "ACTIVE");
    worker4Id = MemberFixture.insert(jdbc, encoder, "worker4@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
    worker = login("worker@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[NOT-02] OPEN 공고에 작업자가 지원하면 구인자에게 APPLICATION_RECEIVED 알림이 한 건 생기고 message에 공고 제목, applicationId에 지원 id가 있다")
  void applyNotifiesPoster() throws Exception {
    long jobId = job("OPEN", 3, 0);

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", jobId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, jobId))
                .session(worker))
        .andExpect(status().isCreated());

    long applicationId =
        jdbc.queryForObject(
            "SELECT id FROM job_application WHERE job_post_id = ?", Long.class, jobId);
    List<Map<String, Object>> rows = notifications(posterId);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0))
        .containsEntry("type", "APPLICATION_RECEIVED")
        .containsEntry("job_post_id", jobId)
        .containsEntry("application_id", applicationId);
    assertThat((String) rows.get(0).get("message")).contains(TITLE);
    assertThat(notifications(workerId)).isEmpty();
  }

  @Test
  @DisplayName("[NOT-02] APPLIED 지원을 구인자가 수락하면 작업자에게 APPLICATION_ACCEPTED가 한 건 생긴다")
  void acceptNotifiesWorker() throws Exception {
    long jobId = job("OPEN", 3, 0);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    act("accept", applicationId, poster, null).andExpect(status().isOk());

    assertThat(types(workerId)).containsExactly("APPLICATION_ACCEPTED");
    assertThat(notifications(workerId).get(0))
        .containsEntry("application_id", applicationId)
        .containsEntry("job_post_id", jobId);
    assertThat(notifications(posterId)).isEmpty();
  }

  @Test
  @DisplayName("[NOT-02] APPLIED 지원을 구인자가 거절하면 작업자에게 APPLICATION_REJECTED가 한 건 생긴다")
  void rejectNotifiesWorker() throws Exception {
    long jobId = job("OPEN", 3, 0);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    act("reject", applicationId, poster, REASON_BODY).andExpect(status().isOk());

    assertThat(types(workerId)).containsExactly("APPLICATION_REJECTED");
    assertThat(notifications(workerId).get(0)).containsEntry("application_id", applicationId);
    assertThat(notifications(posterId)).isEmpty();
  }

  @Test
  @DisplayName(
      "[NOT-02] APPLIED 지원과 ACCEPTED 지원을 각각 작업자가 취소하면 구인자에게 APPLICATION_CANCELED_BY_WORKER가 한 건씩 생긴다")
  void workerCancelNotifiesPoster() throws Exception {
    long jobId = job("OPEN", 3, 1);
    long applied = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    long accepted = accepted(jobId, worker2Id);

    act("cancel", applied, worker, null).andExpect(status().isOk());
    act("cancel", accepted, login("worker2@farm.com"), null).andExpect(status().isOk());

    assertThat(types(posterId))
        .containsExactly("APPLICATION_CANCELED_BY_WORKER", "APPLICATION_CANCELED_BY_WORKER");
    assertThat(notifications(posterId))
        .extracting(row -> row.get("application_id"))
        .containsExactly(applied, accepted);
    assertThat(notifications(workerId)).isEmpty();
  }

  @Test
  @DisplayName(
      "[NOT-02] APPLIED 지원과 ACCEPTED 지원을 각각 구인자가 취소하면 작업자에게 APPLICATION_CANCELED_BY_POSTER가 한 건씩 생긴다")
  void posterCancelNotifiesWorker() throws Exception {
    long jobId = job("OPEN", 3, 1);
    long applied = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    long accepted = accepted(jobId, worker2Id);

    act("cancel", applied, poster, REASON_BODY).andExpect(status().isOk());
    act("cancel", accepted, poster, REASON_BODY).andExpect(status().isOk());

    assertThat(types(workerId)).containsExactly("APPLICATION_CANCELED_BY_POSTER");
    assertThat(types(worker2Id)).containsExactly("APPLICATION_CANCELED_BY_POSTER");
    assertThat(notifications(posterId)).isEmpty();
  }

  @Test
  @DisplayName(
      "[NOT-02] (E-19) APPLIED 2건, ACCEPTED 1건, REJECTED 1건인 공고를 구인자가 취소하면 APPLIED·ACCEPTED였던 작업자 3명에게 JOB_CANCELED가 한 건씩 생기고 REJECTED 작업자에게는 없으며 APPLICATION_CANCELED_BY_POSTER는 0건이다")
  void jobCancelNotifiesActiveWorkers() throws Exception {
    long jobId = job("OPEN", 3, 1);
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    ApplicationFixture.insert(jdbc, jobId, worker2Id, "APPLIED");
    accepted(jobId, worker3Id);
    ApplicationFixture.insert(jdbc, jobId, worker4Id, "REJECTED");

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isOk());

    for (long id : List.of(workerId, worker2Id, worker3Id)) {
      assertThat(types(id)).containsExactly("JOB_CANCELED");
      assertThat(notifications(id).get(0))
          .containsEntry("job_post_id", jobId)
          .containsEntry("application_id", null);
    }
    assertThat(notifications(worker4Id)).isEmpty();
    assertThat(notifications(posterId)).isEmpty();
    assertThat(count("APPLICATION_CANCELED_BY_POSTER")).isZero();
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 진행 중 지원이 없는 공고를 취소하면 알림이 생기지 않는다")
  void jobCancelWithoutActiveApplicationsCreatesNothing() throws Exception {
    long jobId = job("OPEN", 3, 0);
    ApplicationFixture.insert(jdbc, jobId, worker4Id, "REJECTED");

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isOk());

    assertThat(count(null)).isZero();
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 작업자의 APPLIED 지원은 관리자가 그 작업자를 정지하면 SYSTEM 취소되고 알림은 생기지 않는다")
  void suspendCreatesNothing() throws Exception {
    long jobId = job("OPEN", 3, 0);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(
            withToken(post("/api/admin/members/{id}/suspend", workerId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}"))
        .andExpect(status().isOk());

    assertThat(
            jdbc.queryForMap(
                "SELECT status, canceled_by FROM job_application WHERE id = ?", applicationId))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(count(null)).isZero();
  }

  @Test
  @DisplayName("[NOT-02] 정원이 찬 공고의 APPLIED 지원을 수락해 409 HEADCOUNT_FULL이면 알림이 생기지 않는다")
  void headcountFullCreatesNothing() throws Exception {
    long jobId = job("CLOSED", 2, 2);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    act("accept", applicationId, poster, null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HEADCOUNT_FULL"));

    assertThat(count(null)).isZero();
  }

  private ResultActions act(String action, long applicationId, MockHttpSession session, String body)
      throws Exception {
    var request =
        withToken(post("/api/applications/{id}/" + action, applicationId)).session(session);
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    return mockMvc.perform(request);
  }

  private long job(String status, int headcount, int acceptedCount) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today.plusDays(3)));
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, jobId);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ?", acceptedCount, jobId);
    return jobId;
  }

  private long accepted(long jobId, long applicantId) {
    long applicationId = ApplicationFixture.insert(jdbc, jobId, applicantId, "ACCEPTED");
    jdbc.update(
        "UPDATE job_application SET accepted_at = '2031-03-25 10:00:00', decided_at ="
            + " '2031-03-25 10:00:00' WHERE id = ?",
        applicationId);
    WorkScheduleFixture.pending(jdbc, applicationId, applicantId, today.plusDays(3));
    return applicationId;
  }

  private List<Map<String, Object>> notifications(long memberId) {
    return jdbc.queryForList(
        "SELECT type, message, job_post_id, application_id FROM notification WHERE member_id = ?"
            + " ORDER BY id",
        memberId);
  }

  private List<String> types(long memberId) {
    return notifications(memberId).stream().map(row -> (String) row.get("type")).toList();
  }

  private int count(String type) {
    String sql =
        "SELECT COUNT(*) FROM notification WHERE member_id IN (?, ?, ?, ?, ?)"
            + (type == null ? "" : " AND type = '" + type + "'");
    return jdbc.queryForObject(
        sql, Integer.class, posterId, workerId, worker2Id, worker3Id, worker4Id);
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
