package com.farmlink.admin;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ExcelReader;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.StatsFixture;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AdminStatsExcelApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String STATS = "/api/admin/stats";
  private static final String EXCEL = "/api/admin/stats/excel";
  private static final String XLSX =
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
  private static final String PERIOD_ORDER = "시작일이 종료일보다 늦어요. 기간을 다시 골라 주세요.";
  private static final String PERIOD_MAX = "기간은 최대 366일까지 고를 수 있어요.";
  private static final String UNSELECTABLE = "선택할 수 없는 값이에요. 목록에서 다시 골라 주세요.";
  private static final List<String> HEADER =
      List.of(
          "month",
          "regionCode",
          "regionName",
          "postedCount",
          "headcountSum",
          "acceptedCount",
          "matchRate",
          "applicationCount",
          "settlementAmount");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    jdbc.update("DELETE FROM daily_stat");
    MemberFixture.insert(jdbc, passwordEncoder, "stx-admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("stx-admin@farm.com");
  }

  @Test
  @DisplayName("[ADM-03] 두 달, 두 지역의 daily_stat을 같은 조건으로 조회와 엑셀 요청하면 엑셀 데이터 행 수가 조회 결과 행 수와 같다")
  void excelRowCountEqualsStatsCount() throws Exception {
    twoMonthsTwoRegions();

    List<?> stats = JsonPath.read(statsJson(), "$");
    List<List<String>> rows = ExcelReader.rows(download());

    assertThat(stats).hasSize(4);
    assertThat(rows).hasSize(1 + stats.size());
  }

  @Test
  @DisplayName(
      "[ADM-03] 고정 오늘에 통계 엑셀을 받으면 200, xlsx, 파일 이름 farmlink-stats-오늘이고 첫 행이 통계 열 이름 순서이며 데이터 행 순서가 조회 결과와 같다 (D71)")
  void headerFileNameAndOrderMatchStats() throws Exception {
    twoMonthsTwoRegions();

    String json = statsJson();
    byte[] xlsx =
        mockMvc
            .perform(excel("2026-11-01", "2026-12-31"))
            .andExpect(status().isOk())
            .andExpect(content().contentType(XLSX))
            .andExpect(
                header()
                    .string(
                        "Content-Disposition",
                        "attachment; filename=\"farmlink-stats-20310401.xlsx\""))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    List<List<String>> rows = ExcelReader.rows(xlsx);
    List<String> months = JsonPath.read(json, "$[*].month");
    List<String> regions = JsonPath.read(json, "$[*].regionCode");
    List<List<String>> data = rows.subList(1, rows.size());
    assertThat(rows.get(0)).containsExactlyElementsOf(HEADER);
    assertThat(data.stream().map(row -> row.get(0)).toList()).containsExactlyElementsOf(months);
    assertThat(data.stream().map(row -> row.get(1)).toList()).containsExactlyElementsOf(regions);
    assertThat(data.get(0))
        .containsExactly("2026-11", "51", "강원", "2", "3", "1", "33.3", "4", "100000");
  }

  @Test
  @DisplayName(
      "[ADM-03] use_yn = N인 regionCode로 통계 엑셀을 요청하면 400 INVALID_INPUT(field regionCode)이다 (D70)")
  void inactiveRegionIsInvalid() throws Exception {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '48'");

    mockMvc
        .perform(excel("2026-11-01", "2026-11-30").param("regionCode", "48"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("regionCode"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE))
        .andExpect(header().doesNotExist("Content-Disposition"));
  }

  @Test
  @DisplayName("[ADM-03] from > to로 통계 엑셀을 요청하면 400 INVALID_INPUT이다")
  void fromAfterToIsInvalid() throws Exception {
    mockMvc
        .perform(excel("2026-11-02", "2026-11-01"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("to"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(PERIOD_ORDER))
        .andExpect(header().doesNotExist("Content-Disposition"));
  }

  @Test
  @DisplayName("[ADM-03] 기간이 통계 최대 기간 366일보다 하루 긴 367일이면 400 INVALID_INPUT이다")
  void longerThanMaxPeriodIsInvalid() throws Exception {
    mockMvc
        .perform(excel("2026-01-01", "2027-01-02"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("to"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(PERIOD_MAX))
        .andExpect(header().doesNotExist("Content-Disposition"));
  }

  @Test
  @DisplayName("[ADM-03] 기간에 통계 행이 없으면 200이고 헤더 행만 있다")
  void emptyPeriodHasHeaderOnly() throws Exception {
    twoMonthsTwoRegions();

    byte[] xlsx =
        mockMvc
            .perform(excel("2027-01-01", "2027-01-31"))
            .andExpect(status().isOk())
            .andExpect(content().contentType(XLSX))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    assertThat(ExcelReader.rows(xlsx)).containsExactly(HEADER);
  }

  @Test
  @DisplayName("[ADM-03] USER가 통계 엑셀을 요청하면 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, "stx-user@farm.com", "USER", "ACTIVE");

    mockMvc
        .perform(
            get(EXCEL)
                .param("from", "2026-11-01")
                .param("to", "2026-11-30")
                .session(login("stx-user@farm.com")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  private void twoMonthsTwoRegions() {
    stat("2026-12-05", "43", 4, 0, 0, 0, 0L);
    stat("2026-12-05", "51", 3, 0, 0, 0, 0L);
    stat("2026-11-05", "43", 1, 0, 0, 0, 0L);
    stat("2026-11-05", "51", 2, 3, 1, 4, 100_000L);
  }

  private String statsJson() throws Exception {
    return mockMvc
        .perform(get(STATS).param("from", "2026-11-01").param("to", "2026-12-31").session(admin))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private byte[] download() throws Exception {
    return mockMvc
        .perform(excel("2026-11-01", "2026-12-31"))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsByteArray();
  }

  private MockHttpServletRequestBuilder excel(String from, String to) {
    return get(EXCEL).param("from", from).param("to", to).session(admin);
  }

  private void stat(
      String date,
      String region,
      int posted,
      int headcount,
      int accepted,
      int applications,
      long amount) {
    StatsFixture.dailyStat(
        jdbc, LocalDate.parse(date), region, posted, headcount, accepted, applications, amount);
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
