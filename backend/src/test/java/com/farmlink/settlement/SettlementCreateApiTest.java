package com.farmlink.settlement;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasEntry;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Transactional
class SettlementCreateApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired ObjectMapper objectMapper;

  private long posterId;
  private long workerId;
  private LocalDate today;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName(
      "[PAY-01] 일당 120,000원, 근무 3일 중 2일 ATTENDED, 마지막 날 처리로 COMPLETED면 UNPAID 정산 1건, work_days 2, amount 240,000이고 응답 settlementId가 그 id다")
  void completedCreatesSettlement() throws Exception {
    long jobId = job(today.minusDays(2), today.minusDays(1), today);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, today.minusDays(2), "POSTER");
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, today.minusDays(1), "SYSTEM");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today);
    long scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, today);

    JsonNode body = check(scheduleId, "NO_SHOW");

    assertThat(body.get("applicationStatus").asText()).isEqualTo("COMPLETED");
    long settlementId =
        jdbc.queryForObject(
            "SELECT id FROM settlement WHERE application_id = ?", Long.class, applicationId);
    assertThat(body.get("settlementId").asLong()).isEqualTo(settlementId);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isEqualTo(1);
    assertThat(
            jdbc.queryForMap(
                "SELECT status, work_days, amount, daily_wage FROM settlement WHERE id = ?",
                settlementId))
        .containsEntry("status", "UNPAID")
        .containsEntry("work_days", 2)
        .containsEntry("amount", 240000)
        .containsEntry("daily_wage", 120000);
  }

  @Test
  @DisplayName(
      "[PAY-01] 시급 11,500원, 하루 5시간 공고에서 이틀 출근해 정산이 생기면 amount 115,000, hourlyWage 11,500, workMinutes 300이다")
  void hourlyJobKeepsWageAndMinutes() throws Exception {
    long jobId = job(today.minusDays(1), today);
    JobFixture.setHourlyPay(jdbc, jobId, 11500, "13:30", 30, 57500);

    attendTwoDays(jobId);

    settlements()
        .andExpect(jsonPath("$.content[0].amount").value(115000))
        .andExpect(jsonPath("$.content[0].dailyWage").value(57500))
        .andExpect(jsonPath("$.content[0].hourlyWage").value(11500))
        .andExpect(jsonPath("$.content[0].workMinutes").value(300));
  }

  @Test
  @DisplayName("[PAY-01] 끝나는 시간이 있는 일당 공고의 정산은 hourlyWage와 workMinutes가 null이고 금액은 일당 × 출근한 날수다")
  void dailyJobHasNoHourlyWage() throws Exception {
    long jobId = job(today.minusDays(1), today);
    jdbc.update("UPDATE job_post SET end_time = '17:00', rest_minutes = 60 WHERE id = ?", jobId);

    attendTwoDays(jobId);

    settlements()
        .andExpect(jsonPath("$.content[0].amount").value(240000))
        .andExpect(jsonPath("$.content[0]", hasEntry("hourlyWage", null)))
        .andExpect(jsonPath("$.content[0]", hasEntry("workMinutes", null)));
  }

  @Test
  @DisplayName("[PAY-01] 정산이 만들어진 뒤 공고의 시급과 시간이 바뀌어도 정산 조회는 만들 때의 값이다")
  void hourlyValuesAreSnapshot() throws Exception {
    long jobId = job(today.minusDays(1), today);
    JobFixture.setHourlyPay(jdbc, jobId, 11500, "13:00", 0, 57500);
    attendTwoDays(jobId);

    JobFixture.setHourlyPay(jdbc, jobId, 20000, "16:00", 60, 140000);

    settlements()
        .andExpect(jsonPath("$.content[0].amount").value(115000))
        .andExpect(jsonPath("$.content[0].dailyWage").value(57500))
        .andExpect(jsonPath("$.content[0].hourlyWage").value(11500))
        .andExpect(jsonPath("$.content[0].workMinutes").value(300));
  }

  @Test
  @DisplayName("[PAY-01] 근무가 모두 NO_SHOW인 채 마지막 날 처리하면 정산이 없고 settlementId는 null이다")
  void noShowCreatesNothing() throws Exception {
    long jobId = job(today.minusDays(1), today);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.noShow(jdbc, applicationId, workerId, today.minusDays(1));
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today);
    long scheduleId = WorkScheduleFixture.idOf(jdbc, applicationId, today);

    JsonNode body = check(scheduleId, "NO_SHOW");

    assertThat(body.get("applicationStatus").asText()).isEqualTo("NO_SHOW");
    assertThat(body.get("settlementId").isNull()).isTrue();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isZero();
  }

  @Test
  @DisplayName(
      "[PAY-01] 구인자로 UNPAID 정산 2건(합 360,000원)과 PAID 1건이 있을 때 관리자가 회원 상세를 조회하면 activity.unpaidSettlementAsPosterCount 2, unpaidSettlementAsPosterAmount 360000이다")
  void adminDetailCountsUnpaid() throws Exception {
    long jobId = job(today);
    long w2 = MemberFixture.insert(jdbc, encoder, "worker2@farm.com", "USER", "ACTIVE");
    long w3 = MemberFixture.insert(jdbc, encoder, "worker3@farm.com", "USER", "ACTIVE");
    long a1 = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    long a2 = ApplicationFixture.insert(jdbc, jobId, w2, "COMPLETED");
    long a3 = ApplicationFixture.insert(jdbc, jobId, w3, "COMPLETED");
    SettlementFixture.insert(jdbc, a1, posterId, workerId, 120000, 2, "UNPAID");
    SettlementFixture.insert(jdbc, a2, posterId, w2, 120000, 1, "UNPAID");
    SettlementFixture.insert(jdbc, a3, posterId, w3, 120000, 1, "PAID");
    MockHttpSession admin = login("admin@farm.com");

    mockMvc
        .perform(withToken(sameOrigin(get("/api/admin/members/{id}", posterId))).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.unpaidSettlementAsPosterCount").value(2))
        .andExpect(jsonPath("$.activity.unpaidSettlementAsPosterAmount").value(360000));
  }

  @Test
  @DisplayName(
      "[MEM-06] 작업자로 받을 UNPAID 정산 2건(합 360,000원)과 PAID 1건이 있을 때 관리자가 회원 상세를 조회하면 activity.unpaidSettlementAsWorkerCount 2, unpaidSettlementAsWorkerAmount 360000이고 구인자 쪽 값은 0이다")
  void adminDetailCountsUnpaidToReceive() throws Exception {
    SettlementFixture.insert(jdbc, completedApplication(), posterId, workerId, 120000, 2, "UNPAID");
    SettlementFixture.insert(jdbc, completedApplication(), posterId, workerId, 120000, 1, "UNPAID");
    SettlementFixture.insert(jdbc, completedApplication(), posterId, workerId, 120000, 1, "PAID");
    MockHttpSession admin = login("admin@farm.com");

    mockMvc
        .perform(withToken(sameOrigin(get("/api/admin/members/{id}", workerId))).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.unpaidSettlementAsWorkerCount").value(2))
        .andExpect(jsonPath("$.activity.unpaidSettlementAsWorkerAmount").value(360000))
        .andExpect(jsonPath("$.activity.unpaidSettlementAsPosterCount").value(0));
  }

  private long completedApplication() {
    return ApplicationFixture.insert(jdbc, job(today), workerId, "COMPLETED");
  }

  @Test
  @DisplayName(
      "[PAY-01] UNPAID 정산 두 건의 amount 합이 2,147,483,647을 넘어도 관리자 회원 상세의 unpaidSettlementAsPosterAmount가 합계 그대로다")
  void adminDetailSumsBeyondIntRange() throws Exception {
    long jobId = job(today);
    long w2 = MemberFixture.insert(jdbc, encoder, "worker2@farm.com", "USER", "ACTIVE");
    long a1 = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    long a2 = ApplicationFixture.insert(jdbc, jobId, w2, "COMPLETED");
    SettlementFixture.insert(jdbc, a1, posterId, workerId, 1_500_000_000, 1, "UNPAID");
    SettlementFixture.insert(jdbc, a2, posterId, w2, 1_500_000_000, 1, "UNPAID");
    MockHttpSession admin = login("admin@farm.com");

    mockMvc
        .perform(withToken(sameOrigin(get("/api/admin/members/{id}", posterId))).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.unpaidSettlementAsPosterCount").value(2))
        .andExpect(jsonPath("$.activity.unpaidSettlementAsPosterAmount").value(3_000_000_000L));
  }

  private long job(LocalDate... dates) {
    return JobFixture.insert(
        jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(dates));
  }

  private void attendTwoDays(long jobId) throws Exception {
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    WorkScheduleFixture.attended(jdbc, applicationId, workerId, today.minusDays(1), "POSTER");
    WorkScheduleFixture.pending(jdbc, applicationId, workerId, today);
    check(WorkScheduleFixture.idOf(jdbc, applicationId, today), "ATTENDED");
  }

  private ResultActions settlements() throws Exception {
    return mockMvc
        .perform(get("/api/settlements").param("as", "WORKER").session(login("worker@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1));
  }

  private JsonNode check(long scheduleId, String attendance) throws Exception {
    MockHttpSession poster = login("poster@farm.com");
    String json =
        mockMvc
            .perform(
                withToken(patch("/api/schedules/{id}/attendance", scheduleId))
                    .session(poster)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"attendance\":\"%s\"}".formatted(attendance)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return objectMapper.readTree(json);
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
