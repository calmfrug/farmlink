package com.farmlink.admin;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.ExcelReader;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AdminSettlementExcelApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-10T03:00:00Z");
  private static final String XLSX =
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
  private static final int MAX_ROWS = 10_000;
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String PERIOD_ORDER_MESSAGE = "시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.";
  private static final String DATE_RANGE_MESSAGE = "선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.";
  private static final List<String> HEADER =
      List.of(
          "id",
          "applicationId",
          "jobTitle",
          "posterId",
          "posterName",
          "workerId",
          "workerName",
          "dailyWage",
          "workDays",
          "amount",
          "status",
          "paidAt",
          "createdAt",
          "hourlyWage",
          "workMinutes");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private MockHttpSession admin;
  private long posterId;
  private long workerId;
  private long jobId;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("admin@farm.com");
    posterId = MemberFixture.insert(jdbc, passwordEncoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, passwordEncoder, "worker@farm.com", "USER", "ACTIVE");
    jobId = JobFixture.insert(jdbc, posterId, "COMPLETED");
  }

  @Test
  @DisplayName(
      "[ADM-03] PAID 정산 1건과 UNPAID 정산 1건이면 정산 열 이름 순서의 헤더, created_at 내림차순 행, UNPAID 행의 빈 paidAt, 파일 이름 farmlink-settlements-오늘이다")
  void exportsSettlements() throws Exception {
    long paid = settlement("PAID", LocalDateTime.of(2031, 4, 2, 18, 0));
    long unpaid = settlement("UNPAID", LocalDateTime.of(2031, 4, 1, 18, 0));

    byte[] xlsx =
        excel("2031-04-01", "2031-04-02")
            .andExpect(status().isOk())
            .andExpect(content().contentType(XLSX))
            .andExpect(
                header()
                    .string(
                        "Content-Disposition",
                        "attachment; filename=\"farmlink-settlements-20310410.xlsx\""))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    List<List<String>> rows = ExcelReader.rows(xlsx);
    assertThat(rows).hasSize(3);
    assertThat(rows.get(0)).containsExactlyElementsOf(HEADER);
    List<String> paidRow = rows.get(1);
    List<String> unpaidRow = rows.get(2);
    assertThat(paidRow.get(0)).isEqualTo(String.valueOf(paid));
    assertThat(paidRow.get(2)).isEqualTo("사과 수확 일손");
    assertThat(paidRow.get(3)).isEqualTo(String.valueOf(posterId));
    assertThat(paidRow.get(5)).isEqualTo(String.valueOf(workerId));
    assertThat(paidRow.get(7)).isEqualTo("120000");
    assertThat(paidRow.get(8)).isEqualTo("2");
    assertThat(paidRow.get(9)).isEqualTo("240000");
    assertThat(paidRow.get(10)).isEqualTo("PAID");
    assertThat(paidRow.get(11)).isEqualTo("2031-04-02T09:00:00+09:00");
    assertThat(paidRow.get(12)).isEqualTo("2031-04-02T18:00:00+09:00");
    assertThat(unpaidRow.get(0)).isEqualTo(String.valueOf(unpaid));
    assertThat(unpaidRow.get(10)).isEqualTo("UNPAID");
    assertThat(unpaidRow.get(11)).isEmpty();
    assertThat(unpaidRow.get(12)).isEqualTo("2031-04-01T18:00:00+09:00");
  }

  @Test
  @DisplayName("[ADM-03] 시급 정산과 일당 정산이 있으면 정산 엑셀의 마지막 두 열이 hourlyWage와 workMinutes이고 일당 정산은 빈 칸이다")
  void hourlyColumnsAreLast() throws Exception {
    long hourly = settlement("UNPAID", LocalDateTime.of(2031, 4, 2, 18, 0));
    settlement("UNPAID", LocalDateTime.of(2031, 4, 1, 18, 0));
    jdbc.update(
        "UPDATE settlement SET hourly_wage = 11500, work_minutes = 300 WHERE id = ?", hourly);

    List<List<String>> rows = ExcelReader.rows(download("2031-04-01", "2031-04-02"));

    assertThat(lastTwo(rows.get(0))).containsExactly("hourlyWage", "workMinutes");
    assertThat(lastTwo(rows.get(1))).containsExactly("11500", "300");
    assertThat(lastTwo(rows.get(2))).containsExactly("", "");
  }

  @Test
  @DisplayName("[PRV-02] 정산 엑셀의 posterName과 workerName은 가린 이름이고 원문 이름이 없다")
  void masksPosterAndWorkerNames() throws Exception {
    settlement("UNPAID", LocalDateTime.of(2031, 4, 1, 18, 0));

    List<List<String>> rows = ExcelReader.rows(download("2031-04-01", "2031-04-02"));

    assertThat(rows.get(1).get(4)).isEqualTo("김*부");
    assertThat(rows.get(1).get(6)).isEqualTo("김*부");
    assertThat(rows.stream().flatMap(List::stream).toList()).doesNotContain("김농부");
  }

  @Test
  @DisplayName(
      "[ADM-03] created_at이 from 00:00:00, to 23:59:59, to 다음 날 00:00:00, from 전날 23:59:59인 정산 중 앞의 2건만 담긴다")
  void periodIncludesBothEnds() throws Exception {
    long fromStart = settlement("UNPAID", LocalDateTime.of(2031, 4, 1, 0, 0, 0));
    long toEnd = settlement("UNPAID", LocalDateTime.of(2031, 4, 3, 23, 59, 59));
    settlement("UNPAID", LocalDateTime.of(2031, 4, 4, 0, 0, 0));
    settlement("UNPAID", LocalDateTime.of(2031, 3, 31, 23, 59, 59));

    List<List<String>> rows = ExcelReader.rows(download("2031-04-01", "2031-04-03"));

    assertThat(rows.subList(1, rows.size()).stream().map(row -> row.get(0)).toList())
        .containsExactly(String.valueOf(toEnd), String.valueOf(fromStart));
  }

  @Test
  @DisplayName("[ADM-03] from > to이면 400 INVALID_INPUT(field to)이다")
  void fromAfterTo() throws Exception {
    excel("2031-04-02", "2031-04-01")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("to")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(PERIOD_ORDER_MESSAGE)));
  }

  @Test
  @DisplayName("[ADM-03] 양 끝 포함 367일 기간(2031-01-01~2032-01-02)도 200이다")
  void periodOverMaxDaysIsAllowed() throws Exception {
    excel("2031-01-01", "2032-01-02").andExpect(status().isOk());
  }

  @Test
  @DisplayName("[ADM-03] from 또는 to가 없으면 400 INVALID_INPUT(field는 빠진 쪽)이다")
  void fromAndToAreRequired() throws Exception {
    mockMvc
        .perform(
            sameOrigin(get("/api/admin/settlements/excel"))
                .param("to", "2031-04-01")
                .session(admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("from")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
    mockMvc
        .perform(
            sameOrigin(get("/api/admin/settlements/excel"))
                .param("from", "2031-04-01")
                .session(admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("to")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
  }

  @Test
  @DisplayName("[ADM-03] from이 MySQL DATE 범위 밖(0999-12-31)이면 400 INVALID_INPUT(field from)이다")
  void fromOutsideDateRange() throws Exception {
    excel("0999-12-31", "2031-04-01")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("from")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(DATE_RANGE_MESSAGE)));
  }

  @Test
  @DisplayName("[ADM-03] [PRV-03] 기간 안 정산이 행 한도 + 1이면 409 TOO_MANY_ROWS이고 접근 기록이 생기지 않는다")
  void overLimitIsTooManyRows() throws Exception {
    SettlementFixture.insertMany(
        jdbc, jobId, posterId, workerId, MAX_ROWS + 1, LocalDateTime.of(2031, 4, 1, 12, 0));

    excel("2031-04-01", "2031-04-01")
        .andExpect(status().isConflict())
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("TOO_MANY_ROWS"))
        .andExpect(header().doesNotExist("Content-Disposition"));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM admin_access_log", Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("[ADM-03] 기간 안 정산이 0건이면 200이고 헤더 행만 있다")
  void emptyPeriodHasHeaderOnly() throws Exception {
    settlement("UNPAID", LocalDateTime.of(2031, 4, 5, 12, 0));

    List<List<String>> rows = ExcelReader.rows(download("2031-04-01", "2031-04-02"));

    assertThat(rows).containsExactly(HEADER);
  }

  private long settlement(String status, LocalDateTime createdAt) {
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    long id = SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 2, status);
    jdbc.update("UPDATE settlement SET created_at = ? WHERE id = ?", createdAt, id);
    return id;
  }

  private static List<String> lastTwo(List<String> row) {
    return row.subList(row.size() - 2, row.size());
  }

  private byte[] download(String from, String to) throws Exception {
    return excel(from, to)
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsByteArray();
  }

  private ResultActions excel(String from, String to) throws Exception {
    return mockMvc.perform(
        sameOrigin(get("/api/admin/settlements/excel"))
            .param("from", from)
            .param("to", to)
            .session(admin));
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
