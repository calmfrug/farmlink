package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.weather.domain.WeatherForecastRow;
import java.math.BigDecimal;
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
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobDetailApiTest extends SpyBeansIntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private MockHttpSession poster;
  private MockHttpSession other;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
    other = login("other@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[JOB-08] 좌표가 NULL인 공고를 조회하면 latitude·longitude는 null이다")
  void legacyJobHasNullLocation() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.latitude").value(org.hamcrest.Matchers.nullValue()))
        .andExpect(jsonPath("$.longitude").value(org.hamcrest.Matchers.nullValue()));
  }

  @Test
  @DisplayName(
      "[JOB-03] OPEN 공고를 비로그인이 조회하면 200이고 hiddenReason, cancelReason, hasActiveApplications, myApplication은 null이다")
  void anonymousSeesPublicFieldsOnly() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.status").value("OPEN"))
        .andExpect(jsonPath("$.hiddenReason").value(nullValue()))
        .andExpect(jsonPath("$.cancelReason").value(nullValue()))
        .andExpect(jsonPath("$.hasActiveApplications").value(nullValue()))
        .andExpect(jsonPath("$.myApplication").value(nullValue()));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고를 작성자가 아닌 USER가 조회하면 404 NOT_FOUND다")
  void hiddenNotVisibleToOtherUser() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(other))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고를 비로그인이 조회하면 404 NOT_FOUND다")
  void hiddenNotVisibleToAnonymous() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고를 작성자가 조회하면 200이고 hiddenReason이 있다")
  void hiddenVisibleToPoster() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"))
        .andExpect(jsonPath("$.hiddenReason").value("사진이 부족합니다."));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고를 관리자가 조회하면 200이고 hiddenReason이 채워진다")
  void hiddenVisibleToAdminWithReason() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hiddenReason").value("사진이 부족합니다."));
  }

  @Test
  @DisplayName("[JOB-03] (E-05) 작성자가 SUSPENDED인 OPEN 공고를 다른 USER가 조회하면 404 NOT_FOUND다")
  void suspendedPosterHiddenFromOtherUser() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(other))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-03] (E-05) 작성자가 WITHDRAWN인 OPEN 공고를 비로그인이 조회하면 404 NOT_FOUND다")
  void withdrawnPosterHiddenFromAnonymous() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");
    jdbc.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", posterId);

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[JOB-03] (E-05) 작성자가 SUSPENDED인 공고를 관리자가 조회하면 200이다")
  void suspendedPosterVisibleToAdmin() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id));
  }

  @Test
  @DisplayName("[JOB-03] CANCELED 공고를 비로그인이 조회하면 200이고 cancelReason은 null이다")
  void canceledVisibleWithoutReason() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "CANCELED");

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.cancelReason").value(nullValue()));
  }

  @Test
  @DisplayName("[JOB-03] OPEN 공고를 작성자가 조회하면 hasActiveApplications가 false로 채워진다")
  void posterSeesActiveApplicationsFlag() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasActiveApplications").value(false));
  }

  @Test
  @DisplayName("[JOB-03] 작업일을 뒤섞어 등록한 공고를 조회하면 workDates가 오름차순이다")
  void workDatesAscending() throws Exception {
    LocalDate base = LocalDate.of(2031, 4, 1);
    long id =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(base.plusDays(9), base, base.plusDays(4)));

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workDayCount").value(3))
        .andExpect(
            jsonPath("$.workDates")
                .value(
                    contains(
                        base.toString(),
                        base.plusDays(4).toString(),
                        base.plusDays(9).toString())));
  }

  @Test
  @DisplayName("[JOB-03] 사진이 여럿인 공고를 조회하면 files는 id 순이고 thumbnailFileId는 가장 작은 파일 id다")
  void filesAndThumbnail() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN");
    long first = JobFixture.insertFile(jdbc, id, "stored-a");
    long second = JobFixture.insertFile(jdbc, id, "stored-b");

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(other))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.thumbnailFileId").value(first))
        .andExpect(jsonPath("$.files.length()").value(2))
        .andExpect(jsonPath("$.files[0].id").value(first))
        .andExpect(jsonPath("$.files[0].originalName").value("stored-a.png"))
        .andExpect(jsonPath("$.files[1].id").value(second));
  }

  @Test
  @DisplayName("[JOB-03] 없는 id를 조회하면 404 NOT_FOUND다")
  void unknownIdIsNotFound() throws Exception {
    mockMvc
        .perform(get("/api/jobs/{id}", 999999))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName(
      "[JOB-01] 작업일 3일 공고에 날짜별 수락 인원이 다르면 비로그인이 조회해도 dateSlots가 작업일 순서로 날짜별 acceptedCount와 remaining을 준다")
  void dateSlotsPerWorkDate() throws Exception {
    LocalDate d1 = LocalDate.of(2031, 4, 1);
    LocalDate d2 = LocalDate.of(2031, 4, 2);
    LocalDate d3 = LocalDate.of(2031, 4, 3);
    long id =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(d3, d1, d2));
    setAccepted(id, d1, 3);
    setAccepted(id, d2, 1);

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.dateSlots[*].workDate")
                .value(contains("2031-04-01", "2031-04-02", "2031-04-03")))
        .andExpect(jsonPath("$.dateSlots[*].acceptedCount").value(contains(3, 1, 0)))
        .andExpect(jsonPath("$.dateSlots[*].remaining").value(contains(0, 2, 3)))
        .andExpect(jsonPath("$.remainingHeadcount").value(3));
  }

  @Test
  @DisplayName(
      "[APP-02] 답할 지원이 있는 공고를 조회하면 dateSlots의 pendingCount는 작성자에게만 있고 다른 회원, 관리자, 비로그인에게는 null이다")
  void pendingCountsOnlyForPoster() throws Exception {
    LocalDate d1 = LocalDate.of(2031, 4, 1);
    LocalDate d2 = LocalDate.of(2031, 4, 2);
    long id =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(d1, d2));
    long workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, id, workerId, "APPLIED", List.of(d1));

    mockMvc
        .perform(get("/api/jobs/{id}", id).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dateSlots[*].pendingCount").value(contains(1, 0)));
    for (MockHttpSession viewer : List.of(other, admin, new MockHttpSession())) {
      mockMvc
          .perform(get("/api/jobs/{id}", id).session(viewer))
          .andExpect(status().isOk())
          .andExpect(
              jsonPath("$.dateSlots[*].pendingCount").value(contains(nullValue(), nullValue())));
    }
  }

  @Test
  @DisplayName("[APP-02] (D233) 지원이 COMPLETED가 되어도 그 날짜의 수락 인원은 그대로 센다")
  void completedApplicationStillCounts() throws Exception {
    LocalDate d1 = LocalDate.of(2031, 4, 1);
    long id =
        JobFixture.insert(
            jdbc, posterId, "COMPLETED", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(d1));
    long workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, id, workerId, "COMPLETED");
    setAccepted(id, d1, 1);

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dateSlots[0].acceptedCount").value(1))
        .andExpect(jsonPath("$.dateSlots[0].remaining").value(2));
  }

  @Test
  @DisplayName(
      "[WTH-03] 예보가 저장된 작업일 둘 중 하나만 있으면 weather에 그 날짜 하나만 작업 시간대의 최저·최고 기온, 최대 강수확률, 강수 형태, 최대 풍속, 이유 목록이 온다")
  void weatherHasOnlyStoredWorkDateSummary() throws Exception {
    LocalDate stored = LocalDate.of(2031, 4, 2);
    LocalDate missing = LocalDate.of(2031, 4, 3);
    long id =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(stored, missing));
    jdbc.update(
        "UPDATE job_post SET latitude = ?, longitude = ? WHERE id = ?",
        BigDecimal.valueOf(37.5703777777777),
        BigDecimal.valueOf(126.981641666666),
        id);
    insertForecast(60, 127, stored.atTime(7, 59), -20, 99, 2, "20.0");
    insertForecast(60, 127, stored.atTime(8, 0), 20, 10, 0, "2.0");
    insertForecast(60, 127, stored.atTime(9, 0), 36, 70, 1, "6.0");
    insertForecast(60, 127, stored.atTime(10, 0), 18, 80, 3, "10.0");
    insertForecast(60, 127, stored.atTime(16, 0), 40, 90, 2, "15.0");
    clearInvocations(weatherMapper);

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.weather.length()").value(1))
        .andExpect(jsonPath("$.weather[0].workDate").value(stored.toString()))
        .andExpect(jsonPath("$.weather[0].tempMin").value(18))
        .andExpect(jsonPath("$.weather[0].tempMax").value(36))
        .andExpect(jsonPath("$.weather[0].popMax").value(80))
        .andExpect(jsonPath("$.weather[0].precipitation").value("RAIN"))
        .andExpect(jsonPath("$.weather[0].windMax").value(10.0))
        .andExpect(jsonPath("$.weather[0].alerts").value(contains("RAIN_SNOW", "WIND", "HEAT")));
    verify(weatherMapper, times(1)).findForecast(eq(60), eq(127), any(), any());
    verifyNoMoreInteractions(weatherMapper);
  }

  @Test
  @DisplayName("[WTH-03] 좌표가 없는 공고와 예보가 없는 공고는 비로그인 상세 조회에서도 weather가 빈 배열이다")
  void weatherIsEmptyWithoutLocationOrForecast() throws Exception {
    long noCoords = JobFixture.insert(jdbc, posterId, "OPEN");
    LocalDate workDate = LocalDate.of(2031, 4, 2);
    long noForecast =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    jdbc.update(
        "UPDATE job_post SET latitude = ?, longitude = ? WHERE id = ?",
        BigDecimal.valueOf(37.5703777777777),
        BigDecimal.valueOf(126.981641666666),
        noForecast);

    mockMvc
        .perform(get("/api/jobs/{id}", noCoords))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.weather").isEmpty());
    mockMvc
        .perform(get("/api/jobs/{id}", noForecast))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.weather").isEmpty());
  }

  @Test
  @DisplayName("[WTH-03] 예보 값 일부가 null이면 그 항목만 null이고 나머지는 계산된다")
  void weatherKeepsNullElementsNullAndComputesOthers() throws Exception {
    LocalDate workDate = LocalDate.of(2031, 4, 2);
    long id =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDate));
    jdbc.update(
        "UPDATE job_post SET latitude = ?, longitude = ? WHERE id = ?",
        BigDecimal.valueOf(37.5703777777777),
        BigDecimal.valueOf(126.981641666666),
        id);
    insertForecast(60, 127, workDate.atTime(9, 0), null, 10, null, "2.0");

    mockMvc
        .perform(get("/api/jobs/{id}", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.weather.length()").value(1))
        .andExpect(jsonPath("$.weather[0].tempMin").value(nullValue()))
        .andExpect(jsonPath("$.weather[0].tempMax").value(nullValue()))
        .andExpect(jsonPath("$.weather[0].popMax").value(10))
        .andExpect(jsonPath("$.weather[0].precipitation").value("NONE"))
        .andExpect(jsonPath("$.weather[0].windMax").value(2.0))
        .andExpect(jsonPath("$.weather[0].alerts").isEmpty());
  }

  private void insertForecast(
      int nx, int ny, LocalDateTime fcstAt, Integer tmp, Integer pop, Integer pty, String wsd) {
    weatherMapper.upsertAll(
        List.of(
            new WeatherForecastRow(
                nx,
                ny,
                fcstAt,
                fcstAt.minusHours(3),
                tmp,
                pop,
                pty,
                1,
                new BigDecimal(wsd),
                null,
                null,
                fcstAt)));
  }

  private void setAccepted(long jobId, LocalDate date, int count) {
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ? AND work_date = ?",
        count,
        jobId,
        date);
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
