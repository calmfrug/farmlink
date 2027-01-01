package com.farmlink.batch;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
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
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

class BatchAdminApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String TARGET_DATE_MESSAGE = "기준일은 오늘보다 앞 날짜로 고르세요.";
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

  private LocalDate today;
  private MockHttpSession admin;
  private BatchFixture.Hold hold;

  @BeforeEach
  void setUp() throws Exception {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    MemberFixture.insert(jdbc, passwordEncoder, "batch-admin@farm.com", "ADMIN", "ACTIVE");
    MemberFixture.insert(jdbc, passwordEncoder, "batch-user@farm.com", "USER", "ACTIVE");
    admin = login("batch-admin@farm.com");
  }

  @AfterEach
  void tearDown() {
    if (hold != null) {
      hold.release().countDown();
    }
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update("DELETE FROM member WHERE email LIKE 'batch-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] 관리자가 Clock의 어제를 targetDate로 POST /api/admin/batch/daily를 호출하면 Job이 끝나기 전에 200 BatchExecutionItem(STARTED, targetDate 어제)을 받는다")
  void runReturnsStartedBeforeJobEnds() throws Exception {
    hold = BatchFixture.holdCloseRecruiting(dailyBatchTasks);
    LocalDate yesterday = today.minusDays(1);

    String body =
        run(admin, yesterday.toString())
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("STARTED"))
            .andExpect(jsonPath("$.targetDate").value(yesterday.toString()))
            .andExpect(jsonPath("$.startedAt").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();

    long id = ((Number) JsonPath.read(body, "$.id")).longValue();
    assertThat(hold.awaitEntered()).isTrue();
    JobExecution execution = jobRepository.getJobExecution(id);
    assertThat(execution.getStatus()).isEqualTo(BatchStatus.STARTED);
    assertThat(execution.getEndTime()).isNull();
  }

  @Test
  @DisplayName(
      "[BAT-01] Clock의 오늘에 targetDate가 오늘 또는 내일이면 400 INVALID_INPUT(field targetDate)이고 Job 실행이 생기지 않는다")
  void targetDateMustBeBeforeToday() throws Exception {
    for (LocalDate targetDate : List.of(today, today.plusDays(1))) {
      run(admin, targetDate.toString())
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("targetDate")))
          .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(TARGET_DATE_MESSAGE)));
    }

    assertThat(BatchFixture.executionIds(jdbc)).isEmpty();
  }

  @Test
  @DisplayName("[BAT-01] 관리자가 targetDate 없이 수동 실행하면 400 INVALID_INPUT(field targetDate)이다")
  void targetDateIsRequired() throws Exception {
    mockMvc
        .perform(
            withToken(post("/api/admin/batch/daily"))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("targetDate")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));

    assertThat(BatchFixture.executionIds(jdbc)).isEmpty();
  }

  @Test
  @DisplayName("[BAT-01] USER로 로그인해 수동 실행과 실행 이력 조회를 호출하면 둘 다 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    MockHttpSession user = login("batch-user@farm.com");

    run(user, today.minusDays(1).toString())
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(get("/api/admin/batch/executions").session(user))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(BatchFixture.executionIds(jdbc)).isEmpty();
  }

  @Test
  @DisplayName(
      "[BAT-01] 지난 7일 중 그저께가 실패하고 어제가 성공하면 GET /api/admin/batch/failed-dates는 그저께만 주고, 다시 돌려 성공하면 빈 목록이다")
  void failedDatesShowEarlierFailureUntilRerunCompletes() throws Exception {
    doThrow(new IllegalStateException("STATS 실패"))
        .doThrow(new IllegalStateException("STATS 실패"))
        .doCallRealMethod()
        .when(dailyBatchTasks)
        .stats(any());
    runAndWait(today.minusDays(8));
    runAndWait(today.minusDays(2));
    runAndWait(today.minusDays(1));

    failedDates(admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.targetDates").value(contains(today.minusDays(2).toString())));

    runAndWait(today.minusDays(2));

    failedDates(admin).andExpect(jsonPath("$.targetDates").isEmpty());
  }

  @Test
  @DisplayName("[BAT-01] 지난 7일의 첫날이 실패하면 실패한 날짜에 들어가고, 실행한 적이 없으면 빈 목록이다")
  void failedDatesCoverSevenDays() throws Exception {
    failedDates(admin).andExpect(status().isOk()).andExpect(jsonPath("$.targetDates").isEmpty());
    doThrow(new IllegalStateException("STATS 실패")).when(dailyBatchTasks).stats(any());

    runAndWait(today.minusDays(7));

    failedDates(admin)
        .andExpect(jsonPath("$.targetDates").value(contains(today.minusDays(7).toString())));
  }

  @Test
  @DisplayName("[BAT-01] USER로 로그인해 실패한 날짜를 조회하면 403 FORBIDDEN이다")
  void userCannotReadFailedDates() throws Exception {
    failedDates(login("batch-user@farm.com"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName(
      "[BAT-01] 실행이 끝난 뒤 GET /api/admin/batch/executions는 최신순이고 status COMPLETED, endedAt이 있고 steps 이름이 실행 순서다")
  void listsFinishedExecutionsNewestFirst() throws Exception {
    long older = runAndWait(today.minusDays(2));
    long newer = runAndWait(today.minusDays(1));

    mockMvc
        .perform(get("/api/admin/batch/executions").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) newer, (int) older)))
        .andExpect(jsonPath("$.content[0].targetDate").value(today.minusDays(1).toString()))
        .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
        .andExpect(jsonPath("$.content[0].startedAt").isNotEmpty())
        .andExpect(jsonPath("$.content[0].endedAt").isNotEmpty())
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
  }

  @Test
  @DisplayName("[BAT-01] 실행 목록 API의 steps skipCount는 read·process·write skip 수의 합이다")
  void listsSkipCount() throws Exception {
    ApplicationService spied = AopTestUtils.getUltimateTargetObject(applicationService);
    doReturn(List.of(1L)).when(spied).findAutoAttendTargets(any());
    doThrow(new BusinessException(ErrorCode.INVALID_STATE))
        .when(spied)
        .autoAttend(anyList(), any());

    runAndWait(today.minusDays(1));

    mockMvc
        .perform(get("/api/admin/batch/executions").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].steps[2].name").value("AUTO_ATTENDANCE"))
        .andExpect(jsonPath("$.content[0].steps[2].skipCount").value(1))
        .andExpect(jsonPath("$.content[0].steps[0].skipCount").value(0));
  }

  @Test
  @DisplayName("[BAT-01] 실행 이력 3건을 page=0, size=2로 조회하면 2건과 totalElements 3이다")
  void pagesExecutions() throws Exception {
    runAndWait(today.minusDays(3));
    long second = runAndWait(today.minusDays(2));
    long first = runAndWait(today.minusDays(1));
    long otherInstanceId = 900_001L;
    long otherExecutionId = 900_001L;
    LocalDateTime createdAt = LocalDateTime.of(2031, 3, 31, 9, 0);
    jdbc.update(
        "INSERT INTO BATCH_JOB_INSTANCE (JOB_INSTANCE_ID, VERSION, JOB_NAME, JOB_KEY)"
            + " VALUES (?, 0, 'OTHER_JOB', 'other-job-key')",
        otherInstanceId);
    jdbc.update(
        "INSERT INTO BATCH_JOB_EXECUTION (JOB_EXECUTION_ID, VERSION, JOB_INSTANCE_ID,"
            + " CREATE_TIME, START_TIME, END_TIME, STATUS, EXIT_CODE, EXIT_MESSAGE, LAST_UPDATED)"
            + " VALUES (?, 0, ?, ?, ?, ?, 'COMPLETED', 'COMPLETED', '', ?)",
        otherExecutionId,
        otherInstanceId,
        createdAt,
        createdAt,
        createdAt,
        createdAt);
    jdbc.update(
        "INSERT INTO BATCH_JOB_EXECUTION_PARAMS (JOB_EXECUTION_ID, PARAMETER_NAME,"
            + " PARAMETER_TYPE, PARAMETER_VALUE, IDENTIFYING)"
            + " VALUES (?, 'targetDate', 'java.time.LocalDate', ?, 'Y')",
        otherExecutionId,
        today.minusDays(5).toString());

    mockMvc
        .perform(get("/api/admin/batch/executions?page=0&size=2").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) first, (int) second)))
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2));
  }

  @Test
  @DisplayName(
      "[BAT-01] 처리할 대상 데이터가 없는 실행이 끝나면 실행 이력의 STATS를 뺀 steps readCount와 writeCount는 0이고 STATS는 REGION 코드 수다 (D72)")
  void runWithoutTargetsCountsZero() throws Exception {
    jdbc.update("DELETE FROM member WHERE email = 'batch-user@farm.com'");
    jdbc.update("UPDATE member SET phone = NULL WHERE email = 'batch-admin@farm.com'");
    int regions =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM common_code WHERE group_code = 'REGION'", Integer.class);
    runAndWait(today.minusDays(1));

    mockMvc
        .perform(get("/api/admin/batch/executions").session(admin))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[0].steps[*].readCount")
                .value(contains(0, 0, 0, 0, 0, 0, 0, regions, 0, 0, 0, 0, 0, 0, 0, 0)))
        .andExpect(
            jsonPath("$.content[0].steps[*].writeCount")
                .value(contains(0, 0, 0, 0, 0, 0, 0, regions, 0, 0, 0, 0, 0, 0, 0, 0)));
  }

  @Test
  @DisplayName("[BAT-01] Tasklet Step의 처리 건수가 3이면 그 Step의 readCount와 writeCount가 모두 3이다 (D72)")
  void taskletCountIsReadAndWriteCount() throws Exception {
    doReturn(3L).when(dailyBatchTasks).stats(any());

    runAndWait(today.minusDays(1));

    mockMvc
        .perform(get("/api/admin/batch/executions").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].steps[7].name").value("STATS"))
        .andExpect(jsonPath("$.content[0].steps[7].readCount").value(3))
        .andExpect(jsonPath("$.content[0].steps[7].writeCount").value(3))
        .andExpect(jsonPath("$.content[0].steps[0].readCount").value(0));
  }

  private ResultActions failedDates(MockHttpSession session) throws Exception {
    return mockMvc.perform(get("/api/admin/batch/failed-dates").session(session));
  }

  private long runAndWait(LocalDate targetDate) throws Exception {
    String body =
        run(admin, targetDate.toString())
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private ResultActions run(MockHttpSession session, String targetDate) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/batch/daily"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"targetDate\":\"%s\"}".formatted(targetDate)));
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
