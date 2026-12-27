package com.farmlink.job;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobSearchApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String DATE_MESSAGE = "시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.";
  private static final String MIN_WAGE_MESSAGE = "0 이상의 숫자만 입력하세요.";
  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";
  private static final String DATE_RANGE_MESSAGE = "선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private LocalDate D;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    D = LocalDate.now(clock).plusDays(1);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
  }

  @Test
  @DisplayName("[JOB-03] OPEN·HIDDEN·CLOSED·CANCELED 공고가 있으면 조건 없이 검색해도 OPEN만 온다")
  void searchReturnsOnlyOpen() throws Exception {
    long open = job(posterId, "OPEN", 1, D.plusDays(5), D.plusDays(5));
    job(posterId, "HIDDEN", 2, D.plusDays(5), D.plusDays(5));
    job(posterId, "CLOSED", 3, D.plusDays(5), D.plusDays(5));
    job(posterId, "CANCELED", 4, D.plusDays(5), D.plusDays(5));

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) open)));
  }

  @Test
  @DisplayName("[JOB-03] 지역이 다른 OPEN 공고 2건이면 regionCode로 그 지역 공고만 온다")
  void searchFiltersByRegion() throws Exception {
    long gyeongbuk = job(posterId, "OPEN", 1, D, D);
    long seoul = job(posterId, "OPEN", 2, D, D);
    jdbc.update("UPDATE job_post SET region_code = '11' WHERE id = ?", seoul);

    mockMvc
        .perform(get("/api/jobs").param("regionCode", "47"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) gyeongbuk)));
  }

  @Test
  @DisplayName("[JOB-03] 작물·작업 종류가 다른 공고면 cropCode와 workTypeCode를 모두 만족하는 공고만 온다")
  void searchFiltersByCropAndWorkType() throws Exception {
    long match = job(posterId, "OPEN", 1, D, D);
    long otherCrop = job(posterId, "OPEN", 2, D, D);
    long otherWork = job(posterId, "OPEN", 3, D, D);
    jdbc.update("UPDATE job_post SET crop_code = 'VEGETABLE' WHERE id = ?", otherCrop);
    jdbc.update("UPDATE job_post SET work_type_code = 'PRUNING' WHERE id = ?", otherWork);

    mockMvc
        .perform(get("/api/jobs").param("cropCode", "FRUIT").param("workTypeCode", "HARVEST"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) match)));
  }

  @Test
  @DisplayName("[JOB-03] 지역·작물·작업 종류를 여러 개 주면 같은 항목 안은 OR, 항목 사이는 AND다")
  void searchFiltersByMultipleCodes() throws Exception {
    long match1 = job(posterId, "OPEN", 1, D, D);
    long match2 = job(posterId, "OPEN", 2, D, D);
    long wrongRegion = job(posterId, "OPEN", 3, D, D);
    long wrongCrop = job(posterId, "OPEN", 4, D, D);
    jdbc.update(
        "UPDATE job_post SET region_code = '11', crop_code = 'VEGETABLE' WHERE id = ?", match2);
    jdbc.update("UPDATE job_post SET region_code = '26' WHERE id = ?", wrongRegion);
    jdbc.update("UPDATE job_post SET crop_code = 'GRAPE' WHERE id = ?", wrongCrop);

    mockMvc
        .perform(
            get("/api/jobs")
                .param("regionCode", "47,11")
                .param("cropCode", "FRUIT", "VEGETABLE")
                .param("workTypeCode", "HARVEST"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) match2, (int) match1)));
  }

  @Test
  @DisplayName("[JOB-03] 없는 코드가 섞여도 오류 없이 있는 코드의 공고만 오고 없는 코드만 주면 0건이다")
  void searchWithUnknownCodeIsNotAnError() throws Exception {
    long id = job(posterId, "OPEN", 1, D, D);

    mockMvc
        .perform(get("/api/jobs").param("regionCode", "47", "99"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
    mockMvc
        .perform(get("/api/jobs").param("cropCode", "NOPE"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
  }

  @Test
  @DisplayName("[JOB-03] 일당 100,000원과 120,000원 공고에서 minWage=120000이면 120,000원 공고만 온다")
  void searchFiltersByMinWageInclusive() throws Exception {
    long low = job(posterId, "OPEN", 1, D, D);
    long high = job(posterId, "OPEN", 2, D, D);
    jdbc.update("UPDATE job_post SET daily_wage = 100000 WHERE id = ?", low);
    jdbc.update("UPDATE job_post SET daily_wage = 120000 WHERE id = ?", high);

    mockMvc
        .perform(get("/api/jobs").param("minWage", "120000"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) high)));
  }

  @Test
  @DisplayName("[JOB-03] 기간 [D+5, D+7] 공고에 dateFrom=D+7, dateTo=D+9로 검색하면 양 끝이 포함돼 온다")
  void searchOverlapIncludesBoundary() throws Exception {
    long id = job(posterId, "OPEN", 1, D.plusDays(5), D.plusDays(7));

    mockMvc
        .perform(
            get("/api/jobs")
                .param("dateFrom", D.plusDays(7).toString())
                .param("dateTo", D.plusDays(9).toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
  }

  @Test
  @DisplayName("[JOB-03] 기간 [D+5, D+7] 공고에 dateFrom=D+8로 검색하면 빠진다")
  void searchOverlapExcludesAfter() throws Exception {
    long id = job(posterId, "OPEN", 1, D.plusDays(5), D.plusDays(7));

    mockMvc
        .perform(get("/api/jobs").param("dateFrom", D.plusDays(8).toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.content.length()").value(0));
    mockMvc
        .perform(get("/api/jobs").param("dateFrom", D.plusDays(7).toString()))
        .andExpect(jsonPath("$.content[*].id").value(hasItem((int) id)));
  }

  @Test
  @DisplayName("[JOB-03] 기간 [D+5, D+7] 공고에 dateTo=D+5만 주면 포함되고 dateTo=D+4면 빠진다")
  void searchDateToOnly() throws Exception {
    long id = job(posterId, "OPEN", 1, D.plusDays(5), D.plusDays(7));

    mockMvc
        .perform(get("/api/jobs").param("dateTo", D.plusDays(5).toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
    mockMvc
        .perform(get("/api/jobs").param("dateTo", D.plusDays(4).toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
  }

  @Test
  @DisplayName("[JOB-03] 기간 [D+5, D+7] 공고에 dateFrom=D+7만 주면 포함된다")
  void searchDateFromOnly() throws Exception {
    long id = job(posterId, "OPEN", 1, D.plusDays(5), D.plusDays(7));

    mockMvc
        .perform(get("/api/jobs").param("dateFrom", D.plusDays(7).toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
  }

  @Test
  @DisplayName("[JOB-03] dateFrom이 dateTo보다 늦으면 400 INVALID_INPUT이고 field dateTo다")
  void searchRejectsReversedDates() throws Exception {
    mockMvc
        .perform(
            get("/api/jobs")
                .param("dateFrom", D.plusDays(2).toString())
                .param("dateTo", D.plusDays(1).toString()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("dateTo"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(DATE_MESSAGE));
  }

  @ParameterizedTest
  @CsvSource({
    "+10000-01-01, , dateFrom",
    ", +10000-01-01, dateTo",
    "0999-12-31, , dateFrom",
    "0999-12-31, +10000-01-01, dateFrom",
    "+10000-01-01, 2031-03-01, dateFrom"
  })
  @DisplayName(
      "[JOB-03] dateFrom·dateTo가 MySQL DATE 범위 밖이면 400 INVALID_INPUT이고 둘 다 밖이면 field dateFrom 하나만 온다")
  void searchRejectsDateOutOfMysqlRange(String dateFrom, String dateTo, String field)
      throws Exception {
    MockHttpServletRequestBuilder request = get("/api/jobs");
    if (dateFrom != null) {
      request.param("dateFrom", dateFrom);
    }
    if (dateTo != null) {
      request.param("dateTo", dateTo);
    }
    mockMvc
        .perform(request)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value(field))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(DATE_RANGE_MESSAGE));
  }

  @Test
  @DisplayName("[JOB-03] dateFrom = 1000-01-01, dateTo = 9999-12-31이면 범위 안이라 200이다")
  void searchAcceptsMysqlDateBounds() throws Exception {
    long id = job(posterId, "OPEN", 1, D.plusDays(5), D.plusDays(7));
    mockMvc
        .perform(get("/api/jobs").param("dateFrom", "1000-01-01").param("dateTo", "9999-12-31"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
  }

  @Test
  @DisplayName("[JOB-03] minWage가 음수면 400 INVALID_INPUT이고 field minWage다")
  void searchRejectsNegativeMinWage() throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("minWage", "-1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("minWage"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MIN_WAGE_MESSAGE));
  }

  @Test
  @DisplayName("[JOB-03] 허용 목록 밖 sort면 400 INVALID_INPUT이고 field sort다")
  void searchRejectsUnknownSort() throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("sort", "id; DROP TABLE job_post"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("sort"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(TYPE_MISMATCH));
  }

  @Test
  @DisplayName("[JOB-03] size=101이면 400 INVALID_INPUT이고 size=100은 200이다")
  void searchPageSizeLimit() throws Exception {
    job(posterId, "OPEN", 1, D, D);

    mockMvc
        .perform(get("/api/jobs").param("size", "101"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("size"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("페이지 크기는 1~100 사이로 입력하세요."));
    mockMvc
        .perform(get("/api/jobs").param("size", "100"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1));
  }

  @Test
  @DisplayName("[JOB-03] 일당이 다른 공고 3건이면 sort=wageDesc는 일당 내림차순이고 같은 일당은 id 내림차순이다")
  void searchSortsByWageDesc() throws Exception {
    long a = job(posterId, "OPEN", 1, D, D);
    long b = job(posterId, "OPEN", 2, D, D);
    long c = job(posterId, "OPEN", 3, D, D);
    jdbc.update("UPDATE job_post SET daily_wage = 100000 WHERE id = ?", a);
    jdbc.update("UPDATE job_post SET daily_wage = 150000 WHERE id = ?", b);
    jdbc.update("UPDATE job_post SET daily_wage = 100000 WHERE id = ?", c);

    mockMvc
        .perform(get("/api/jobs").param("sort", "wageDesc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) b, (int) c, (int) a)));
  }

  @Test
  @DisplayName("[JOB-03] 일당 50,000원 공고와 하루 급여가 48,000원인 시급 공고는 sort=wageDesc에서 일당 공고가 먼저다")
  void hourlyJobSortsByDailyWage() throws Exception {
    long daily = job(posterId, "OPEN", 1, D, D);
    long hourly = job(posterId, "OPEN", 2, D, D);
    jdbc.update("UPDATE job_post SET daily_wage = 50000 WHERE id = ?", daily);
    jdbc.update(
        "UPDATE job_post SET start_time = '09:00', end_time = '13:00', hourly_wage = 12000,"
            + " daily_wage = 48000 WHERE id = ?",
        hourly);

    mockMvc
        .perform(get("/api/jobs").param("sort", "wageDesc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) daily, (int) hourly)))
        .andExpect(jsonPath("$.content[1].hourlyWage").value(12_000));
  }

  @Test
  @DisplayName("[JOB-03] 첫 작업일이 다른 공고 3건이면 sort=workDateAsc는 첫 작업일 오름차순이다")
  void searchSortsByWorkDateAsc() throws Exception {
    long late = job(posterId, "OPEN", 1, D.plusDays(9), D.plusDays(9));
    long early = job(posterId, "OPEN", 2, D.plusDays(3), D.plusDays(3));
    long mid = job(posterId, "OPEN", 3, D.plusDays(6), D.plusDays(6));

    mockMvc
        .perform(get("/api/jobs").param("sort", "workDateAsc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) early, (int) mid, (int) late)));
  }

  @Test
  @DisplayName("[JOB-03] workDateAsc에서 첫 작업일이 같은 공고는 id 오름차순이다")
  void searchWorkDateAscTieBreaksByIdAsc() throws Exception {
    long a = job(posterId, "OPEN", 1, D.plusDays(3), D.plusDays(3));
    long b = job(posterId, "OPEN", 2, D.plusDays(3), D.plusDays(3));

    mockMvc
        .perform(get("/api/jobs").param("sort", "workDateAsc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) a, (int) b)));
  }

  @Test
  @DisplayName("[JOB-03] sort가 없으면 최신순(created_at, id 내림차순)이다")
  void searchDefaultsToLatest() throws Exception {
    long first = job(posterId, "OPEN", 1, D, D);
    long second = job(posterId, "OPEN", 2, D, D);
    long tie = job(posterId, "OPEN", 2, D, D);

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[*].id").value(contains((int) tie, (int) second, (int) first)));
  }

  @Test
  @DisplayName("[JOB-03] OPEN 공고 25건이면 size=10의 첫 쪽은 content 10건, totalElements 25이고 다음 쪽이 있다")
  void searchPaginates() throws Exception {
    for (int i = 0; i < 25; i++) {
      job(posterId, "OPEN", 1, D, D);
    }

    mockMvc
        .perform(get("/api/jobs").param("size", "10"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(10))
        .andExpect(jsonPath("$.nextCursor").isNotEmpty())
        .andExpect(jsonPath("$.totalElements").value(25))
        .andExpect(jsonPath("$.totalCapped").value(false));
  }

  @Test
  @DisplayName("[JOB-03] (E-05) 작성자가 SUSPENDED인 OPEN 공고는 결과와 totalElements에 없다")
  void searchHidesSuspendedPoster() throws Exception {
    long visible = job(posterId, "OPEN", 1, D, D);
    long suspended = MemberFixture.insert(jdbc, encoder, "sus@farm.com", "USER", "SUSPENDED");
    job(suspended, "OPEN", 2, D, D);

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) visible)));
  }

  @Test
  @DisplayName("[JOB-03] (E-05) 작성자가 WITHDRAWN인 OPEN 공고는 결과에 없다")
  void searchHidesWithdrawnPoster() throws Exception {
    long visible = job(posterId, "OPEN", 1, D, D);
    long withdrawn = MemberFixture.insert(jdbc, encoder, "wd@farm.com", "USER", "WITHDRAWN");
    job(withdrawn, "OPEN", 2, D, D);

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) visible)));
  }

  @Test
  @DisplayName("[JOB-03] 사진 2장이 있는 OPEN 공고를 검색하면 thumbnailFileId가 작은 id다")
  void searchThumbnailIsSmallestFileId() throws Exception {
    long id = job(posterId, "OPEN", 1, D, D);
    long first = JobFixture.insertFile(jdbc, id, "a");
    long second = JobFixture.insertFile(jdbc, id, "b");

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].thumbnailFileId").value((int) first))
        .andExpect(jsonPath("$.content[0].id").value((int) id));
    org.assertj.core.api.Assertions.assertThat(first).isLessThan(second);
  }

  @Test
  @DisplayName("[JOB-03] headcount 3, accepted_count 1인 공고를 검색하면 remainingHeadcount가 2다")
  void searchRemainingHeadcount() throws Exception {
    long id = job(posterId, "OPEN", 1, D, D);
    jdbc.update("UPDATE job_post SET headcount = 3 WHERE id = ?", id);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", id);

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].headcount").value(3))
        .andExpect(jsonPath("$.content[0].remainingHeadcount").value(2))
        .andExpect(jsonPath("$.content[0].workDayCount").value(1))
        .andExpect(jsonPath("$.content[0].regionName").value("경북"))
        .andExpect(jsonPath("$.content[0].editable").doesNotExist());
  }

  @Test
  @DisplayName("[JOB-03] 날짜별 남은 인원이 다른 공고를 검색하면 remainingHeadcount가 날짜별 남은 인원의 최댓값이다")
  void searchRemainingHeadcountIsMaxOverDates() throws Exception {
    long id = job(posterId, "OPEN", 1, D, D.plusDays(1));
    jdbc.update("UPDATE job_post SET headcount = 3 WHERE id = ?", id);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        id,
        D);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = ? AND work_date = ?",
        id,
        D.plusDays(1));

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].remainingHeadcount").value(1));
  }

  @Test
  @DisplayName("[JOB-03] 비로그인으로 검색하면 200이다")
  void searchIsPublic() throws Exception {
    mockMvc.perform(get("/api/jobs")).andExpect(status().isOk());
  }

  private long job(long owner, String status, int hour, LocalDate first, LocalDate last) {
    List<LocalDate> dates = first.equals(last) ? List.of(first) : List.of(first, last);
    return JobFixture.insert(jdbc, owner, status, LocalDateTime.of(2031, 3, 1, hour, 0), dates);
  }
}
