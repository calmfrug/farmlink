package com.farmlink.batch;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.batch.service.DailyBatchSuccessSignal;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

class DailyJobFlowApiTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-08-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-08-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 7, 31);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 7, 1, 9, 0);
  private static final LocalDateTime IN_TARGET = LocalDateTime.of(2031, 7, 31, 10, 0);
  private static final List<String> STEP_ORDER =
      List.of(
          "CLOSE_RECRUITING",
          "EXPIRE_APPLICATIONS",
          "AUTO_ATTENDANCE",
          "ATTENDANCE_NOTICE",
          "COMPLETE_POSTS",
          "RETRY_EXPIRE_APPLICATIONS",
          "GRADE",
          "STATS",
          "RESTORE_BLINDED",
          "REMIND_WORK",
          "COLLECT_WEATHER",
          "ALERT_WEATHER",
          "REENCRYPT_PHONE",
          "REENCRYPT_HISTORY_PHONE",
          "PURGE_WITHDRAWN",
          "PURGE_NOTIFICATIONS");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired DailyBatchSuccessSignal successSignal;

  private MockHttpSession admin;
  private long poster;
  private int seq;
  private Targets targets;

  private record Targets(
      long expiredJob,
      long appliedApplication,
      long autoJob,
      long autoApplication,
      long finishedJob,
      long gradeMember) {}

  @BeforeEach
  void setUp() throws Exception {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    MemberFixture.insert(jdbc, passwordEncoder, "djf-admin@farm.com", "ADMIN", "ACTIVE");
    poster = MemberFixture.insert(jdbc, passwordEncoder, "djf-poster@farm.com", "USER", "ACTIVE");
    admin = login("djf-admin@farm.com");
    targets = arrangeTargets();
  }

  @AfterEach
  void tearDown() {
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM grade_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'djf-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'djf-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] 각 Step의 대상이 있을 때 수동 실행 API로 실행하고 끝나기를 기다리면 실행 이력 steps가 CLOSE_RECRUITING, EXPIRE_APPLICATIONS, AUTO_ATTENDANCE, ATTENDANCE_NOTICE, COMPLETE_POSTS, RETRY_EXPIRE_APPLICATIONS, GRADE, STATS, RESTORE_BLINDED, REMIND_WORK, COLLECT_WEATHER, ALERT_WEATHER, REENCRYPT_PHONE, REENCRYPT_HISTORY_PHONE, PURGE_WITHDRAWN, PURGE_NOTIFICATIONS 순서로 모두 COMPLETED이고 각 대상이 기대 상태다")
  void runsAllStepsInOrderAndUpdatesTargets() throws Exception {
    long id = runAndWait();

    mockMvc
        .perform(get("/api/admin/batch/executions").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value((int) id))
        .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
        .andExpect(jsonPath("$.content[0].steps[*].name").value(contains(STEP_ORDER.toArray())))
        .andExpect(
            jsonPath("$.content[0].steps[*].status")
                .value(
                    contains(
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED",
                        "COMPLETED")));
    assertThat(jobStatus(targets.expiredJob())).isEqualTo("CLOSED");
    assertThat(application(targets.appliedApplication()))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(application(targets.autoApplication())).containsEntry("status", "COMPLETED");
    assertThat(
            jdbc.queryForList(
                "SELECT attendance, checked_by FROM work_schedule WHERE application_id = ?",
                targets.autoApplication()))
        .hasSize(2)
        .allSatisfy(row ->
            assertThat(row)
                .containsEntry("attendance", "ATTENDED")
                .containsEntry("checked_by", "SYSTEM"));
    assertThat(
            jdbc.queryForList(
                "SELECT work_days, amount FROM settlement WHERE application_id = ?",
                targets.autoApplication()))
        .singleElement()
        .satisfies(
            row -> assertThat(row).containsEntry("work_days", 2).containsEntry("amount", 240000));
    assertThat(jobStatus(targets.autoJob())).isEqualTo("COMPLETED");
    assertThat(jobStatus(targets.finishedJob())).isEqualTo("COMPLETED");
    assertThat(
            jdbc.queryForObject(
                "SELECT grade_code FROM member WHERE id = ?", String.class, targets.gradeMember()))
        .isEqualTo("NORMAL");
    assertThat(
            jdbc.queryForList(
                "SELECT before_grade, after_grade, change_type FROM grade_history"
                    + " WHERE member_id = ?",
                targets.gradeMember()))
        .containsExactly(
            Map.of("before_grade", "SPROUT", "after_grade", "NORMAL", "change_type", "AUTO"));
    assertThat(
            jdbc.queryForList(
                "SELECT posted_count, headcount_sum, accepted_count, application_count"
                    + " FROM daily_stat WHERE stat_date = ? AND region_code = '47'",
                TARGET))
        .containsExactly(
            Map.of(
                "posted_count", 2,
                "headcount_sum", 11,
                "accepted_count", 2,
                "application_count", 1));
  }

  @Test
  @DisplayName(
      "[BAT-01] 위 실행이 COMPLETED인 뒤 같은 targetDate로 다시 실행하면 work_schedule, settlement, grade_history, daily_stat, job_application 행 수와 상태가 첫 실행 뒤와 같다")
  void rerunKeepsRowsAndStates() throws Exception {
    long first = runAndWait();
    assertThat(jobRepository.getJobExecution(first).getStatus()).isEqualTo(BatchStatus.COMPLETED);
    Map<String, List<Map<String, Object>>> before = snapshot();
    assertThat(before.get("work_schedule")).hasSize(2);
    assertThat(before.get("settlement")).hasSize(1);
    assertThat(before.get("grade_history")).hasSize(1);
    assertThat(before.get("daily_stat")).hasSize((int) regionCount());
    assertThat(before.get("job_application")).hasSize(5);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    long second = runAndWait();

    JobExecution rerun = jobRepository.getJobExecution(second);
    assertThat(rerun.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(rerun.getJobInstance().getId())
        .isNotEqualTo(jobRepository.getJobExecution(first).getJobInstance().getId());
    assertThat(snapshot()).isEqualTo(before);
  }

  @Test
  @DisplayName("[BAT-01] 어제 기준일의 실행이 COMPLETED로 끝나면 설정한 주소로 성공 신호를 보낸다")
  void completedRunSendsSuccessSignal() throws Exception {
    CountDownLatch received = new CountDownLatch(1);
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          exchange.sendResponseHeaders(200, -1);
          exchange.close();
          received.countDown();
        });
    server.start();
    Object originalUrl = ReflectionTestUtils.getField(successSignal, "url");
    ReflectionTestUtils.setField(
        successSignal, "url", "http://127.0.0.1:" + server.getAddress().getPort() + "/");
    try {
      long id = runAndWait();

      assertThat(received.await(10, TimeUnit.SECONDS)).isTrue();
      assertThat(jobRepository.getJobExecution(id).getStatus()).isEqualTo(BatchStatus.COMPLETED);
    } finally {
      ReflectionTestUtils.setField(successSignal, "url", originalUrl);
      server.stop(0);
    }
  }

  private Targets arrangeTargets() {
    long expiredJob = job("OPEN", List.of(TARGET, TARGET.plusDays(2)), 3, 0);
    long appliedApplication =
        ApplicationFixture.insert(jdbc, expiredJob, worker(), "APPLIED", IN_TARGET);

    List<LocalDate> autoDates = List.of(TARGET.minusDays(4), TARGET.minusDays(3));
    long autoJob = job("CLOSED", autoDates, 1, 1);
    jdbc.update("UPDATE job_post SET daily_wage = 120000 WHERE id = ?", autoJob);
    long autoWorker = worker();
    long autoApplication = ApplicationFixture.insert(jdbc, autoJob, autoWorker, "ACCEPTED");
    for (LocalDate date : autoDates) {
      WorkScheduleFixture.pending(jdbc, autoApplication, autoWorker, date);
    }

    long finishedJob = job("CLOSED", List.of(TARGET.minusDays(1)), 3, 0);

    long gradeMember = worker();
    long gradeJob = job("CLOSED", List.of(TARGET.plusDays(30)), 3, 0);
    for (int i = 0; i < 3; i++) {
      ApplicationFixture.insertFinished(jdbc, gradeJob, gradeMember, "COMPLETED", IN_TARGET);
    }
    for (int i = 0; i < 2; i++) {
      long otherPoster = MemberFixture.insertCounterpart(jdbc, "djf-deal" + i + "@farm.com");
      long otherJob =
          JobFixture.insert(jdbc, otherPoster, "CLOSED", CREATED_AT, List.of(TARGET.plusDays(30)));
      ApplicationFixture.insertFinished(jdbc, otherJob, gradeMember, "COMPLETED", IN_TARGET);
    }

    job("COMPLETED", List.of(TARGET), 5, 2);
    return new Targets(
        expiredJob, appliedApplication, autoJob, autoApplication, finishedJob, gradeMember);
  }

  private Map<String, List<Map<String, Object>>> snapshot() {
    return Map.of(
        "work_schedule",
        jdbc.queryForList(
            "SELECT ws.id, ws.attendance, ws.checked_by FROM work_schedule ws"
                + " JOIN job_application a ON a.id = ws.application_id"
                + " JOIN job_post jp ON jp.id = a.job_post_id"
                + " WHERE jp.poster_id = ? ORDER BY ws.id",
            poster),
        "settlement",
        jdbc.queryForList(
            "SELECT id, application_id, amount, status FROM settlement WHERE poster_id = ?"
                + " ORDER BY id",
            poster),
        "grade_history",
        jdbc.queryForList(
            "SELECT id, member_id, after_grade FROM grade_history WHERE member_id IN"
                + " (SELECT id FROM member WHERE email LIKE 'djf-%@farm.com') ORDER BY id"),
        "daily_stat",
        jdbc.queryForList(
            "SELECT region_code, posted_count, headcount_sum, accepted_count, application_count,"
                + " settlement_amount FROM daily_stat WHERE stat_date = ? ORDER BY region_code",
            TARGET),
        "job_application",
        jdbc.queryForList(
            "SELECT a.id, a.status, a.canceled_by, a.finished_at FROM job_application a"
                + " JOIN job_post jp ON jp.id = a.job_post_id"
                + " WHERE jp.poster_id = ? ORDER BY a.id",
            poster));
  }

  private long job(String status, List<LocalDate> workDates, int headcount, int acceptedCount) {
    long id = JobFixture.insert(jdbc, poster, status, CREATED_AT, workDates);
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, id);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ?", acceptedCount, id);
    return id;
  }

  private long worker() {
    seq++;
    return MemberFixture.insert(
        jdbc, passwordEncoder, "djf-worker" + seq + "@farm.com", "USER", "ACTIVE");
  }

  private String jobStatus(long id) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, id);
  }

  private Map<String, Object> application(long id) {
    return jdbc.queryForMap("SELECT status, canceled_by FROM job_application WHERE id = ?", id);
  }

  private long regionCount() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM common_code WHERE group_code = 'REGION'", Long.class);
  }

  private long runAndWait() throws Exception {
    String body =
        mockMvc
            .perform(
                withToken(post("/api/admin/batch/daily"))
                    .session(admin)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"targetDate\":\"%s\"}".formatted(TARGET)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    return ((Number) JsonPath.read(body, "$.id")).longValue();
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
