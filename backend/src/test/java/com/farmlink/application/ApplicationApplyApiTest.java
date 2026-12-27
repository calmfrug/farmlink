package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationApplyApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private LocalDate today;
  private MockHttpSession worker;
  private MockHttpSession poster;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    worker = login("worker@farm.com");
    poster = login("poster@farm.com");
  }

  @Test
  @DisplayName("[APP-01] OPEN 공고에 다른 USER가 지원하면 201 APPLIED이고 applied_at이 기록된다")
  void applies() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    apply(jobId, worker)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("APPLIED"))
        .andExpect(jsonPath("$.job.id").value(jobId))
        .andExpect(jsonPath("$.job.title").value("사과 수확 일손"))
        .andExpect(jsonPath("$.job.status").value("OPEN"))
        .andExpect(jsonPath("$.job.firstWorkDate").value(today.plusDays(2).toString()))
        .andExpect(jsonPath("$.job.lastWorkDate").value(today.plusDays(2).toString()))
        .andExpect(jsonPath("$.job.dailyWage").value(120000))
        .andExpect(jsonPath("$.poster.id").value(posterId))
        .andExpect(jsonPath("$.poster.name").isNotEmpty())
        .andExpect(jsonPath("$.applicant").doesNotExist())
        .andExpect(jsonPath("$.reviewable").value(false))
        .andExpect(jsonPath("$.myReviewWritten").value(false));

    assertThat(
            jdbc.queryForObject(
                "SELECT applied_at FROM job_application WHERE job_post_id = ? AND applicant_id = ?",
                LocalDateTime.class,
                jobId,
                workerId))
        .isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[APP-01] 시급 공고에 지원하면 응답의 공고 요약에 시급, 시작·끝 시간, 쉬는 시간, 지역 이름이 있다")
  void jobSummaryHasPayAndTime() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    JobFixture.setHourlyPay(jdbc, jobId, 11500, "13:30", 30, 57500);

    apply(jobId, worker)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.job.dailyWage").value(57500))
        .andExpect(jsonPath("$.job.hourlyWage").value(11500))
        .andExpect(jsonPath("$.job.startTime").value("08:00"))
        .andExpect(jsonPath("$.job.endTime").value("13:30"))
        .andExpect(jsonPath("$.job.restMinutes").value(30))
        .andExpect(jsonPath("$.job.regionName").value("경북"));
  }

  @Test
  @DisplayName("[APP-01] HIDDEN 공고에 지원하면 404 NOT_FOUND다 (검사 1)")
  void pendingJobIsNotFound() throws Exception {
    long jobId = job("HIDDEN", today.plusDays(2));

    apply(jobId, worker)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 작성자가 SUSPENDED인 OPEN 공고에 지원하면 404 NOT_FOUND다 (검사 1)")
  void suspendedPosterJobIsNotFound() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    apply(jobId, worker)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 없는 공고에 지원하면 404 NOT_FOUND다")
  void unknownJobIsNotFound() throws Exception {
    apply(999_999L, worker, dates(today.plusDays(2)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[APP-01] 본인 OPEN 공고에 지원하면 409 INVALID_STATE다 (검사 3)")
  void ownJobIsInvalidState() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    apply(jobId, poster)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] CLOSED 공고에 지원하면 409 INVALID_STATE다 (검사 4)")
  void closedJobIsInvalidState() throws Exception {
    long jobId = job("CLOSED", today.plusDays(2));

    apply(jobId, worker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 첫 작업일이 오늘인 OPEN 공고에 지원하면 409 INVALID_STATE다 (검사 5, 경계값)")
  void firstWorkDateTodayIsInvalidState() throws Exception {
    long jobId = job("OPEN", today);

    apply(jobId, worker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 첫 작업일이 내일인 OPEN 공고에 지원하면 201이다 (경계값)")
  void firstWorkDateTomorrowIsCreated() throws Exception {
    long jobId = job("OPEN", today.plusDays(1));

    apply(jobId, worker).andExpect(status().isCreated());

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-01] 같은 공고에 APPLIED 지원이 있는 작업자가 다시 지원하면 409 DUPLICATE다 (검사 7)")
  void duplicateApplication() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    apply(jobId, worker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-01] (E-06) 같은 공고에 REJECTED 지원 행이 있는 작업자가 지원하면 409 INVALID_STATE다 (검사 8)")
  void rejectedApplicantCannotReapply() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    ApplicationFixture.insert(jdbc, jobId, workerId, "REJECTED");

    apply(jobId, worker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[APP-01] ADMIN으로 로그인해 지원하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    apply(jobId, login("admin@farm.com"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 비로그인으로 지원하면 401 UNAUTHORIZED다")
  void anonymousIsUnauthorized() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", jobId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, jobId)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 지원한 작업자가 공고 상세를 조회하면 myApplication이 {id, APPLIED}다")
  void detailShowsMyApplication() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.myApplication.id").value(applicationId))
        .andExpect(jsonPath("$.myApplication.status").value("APPLIED"));
  }

  @Test
  @DisplayName(
      "[APP-01] 작업일 3일 중 2일을 골라 지원한 작업자가 공고 상세를 조회하면 myApplication.workDates가 고른 2일이고 오름차순이다")
  void detailShowsMyApplicationWorkDates() throws Exception {
    LocalDate d1 = today.plusDays(2);
    LocalDate d2 = today.plusDays(3);
    LocalDate d3 = today.plusDays(4);
    long jobId = jobOf("OPEN", d1, d2, d3);
    apply(jobId, worker, dates(d3, d1)).andExpect(status().isCreated());

    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(worker))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.myApplication.workDates").value(contains(d1.toString(), d3.toString())));
  }

  @Test
  @DisplayName("[APP-01] 비로그인, 지원한 적 없는 작업자, 관리자가 공고 상세를 조회하면 myApplication은 null이다")
  void detailHidesMyApplication() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    mockMvc
        .perform(get("/api/jobs/{id}", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.myApplication").doesNotExist());
    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.myApplication").doesNotExist());
    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(login("admin@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.myApplication").doesNotExist());
  }

  @Test
  @DisplayName("[APP-01] APPLIED 지원이 있는 공고를 작성자가 상세 조회하면 hasActiveApplications가 true다")
  void detailShowsActiveApplications() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasActiveApplications").value(true));
  }

  @Test
  @DisplayName("[APP-01] 지원 이력이 있는 공고를 작성자가 내 공고로 조회하면 deletable이 false다")
  void mineIsNotDeletableWithApplication() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    ApplicationFixture.insert(jdbc, jobId, workerId, "CANCELED");

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(jobId))
        .andExpect(jsonPath("$.content[0].deletable").value(false));
  }

  @Test
  @DisplayName("[APP-01] 지원 이력이 있는 공고와 없는 공고가 섞인 내 공고를 조회하면 deletable이 각각 false와 true다")
  void mineDeletableMixedPage() throws Exception {
    long withApplication = job("OPEN", today.plusDays(2));
    long without = job("OPEN", today.plusDays(3));
    ApplicationFixture.insert(jdbc, withApplication, workerId, "APPLIED");

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[?(@.id==%d)].deletable".formatted(withApplication)).value(false))
        .andExpect(jsonPath("$.content[?(@.id==%d)].deletable".formatted(without)).value(true));
  }

  @Test
  @DisplayName(
      "[APP-01] 작업일 3일 공고에서 그중 2일을 골라 지원하면 201 APPLIED이고 workDates가 고른 2일이며 job_application_date가 2행이다")
  void appliesWithChosenDates() throws Exception {
    LocalDate d1 = today.plusDays(2);
    LocalDate d2 = today.plusDays(3);
    LocalDate d3 = today.plusDays(4);
    long jobId = jobOf("OPEN", d1, d2, d3);

    apply(jobId, worker, dates(d1, d3))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("APPLIED"))
        .andExpect(jsonPath("$.workDates").value(contains(d1.toString(), d3.toString())));

    assertThat(dateRows(jobId)).isEqualTo(2);
  }

  @Test
  @DisplayName("[APP-01] 작업일 전체를 골라 지원하면 201이고 workDates가 전체다")
  void appliesWithAllDates() throws Exception {
    LocalDate d1 = today.plusDays(2);
    LocalDate d2 = today.plusDays(3);
    LocalDate d3 = today.plusDays(4);
    long jobId = jobOf("OPEN", d1, d2, d3);

    apply(jobId, worker, dates(d3, d1, d2))
        .andExpect(status().isCreated())
        .andExpect(
            jsonPath("$.workDates").value(contains(d1.toString(), d2.toString(), d3.toString())));

    assertThat(dateRows(jobId)).isEqualTo(3);
  }

  @Test
  @DisplayName("[APP-01] 본문이 없으면 400 INVALID_INPUT(field workDates)이고 지원 행이 생기지 않는다")
  void missingBodyIsInvalid() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    applyWithoutBody(jobId, worker)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("필수 항목입니다. 값을 입력하거나 고르세요.")));

    assertThat(countOf(jobId)).isZero();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"{}", "{\"workDates\":[]}", "{\"workDates\":null}", "{\"workDates\":[null]}"})
  @DisplayName(
      "[APP-01] workDates가 없음·빈 배열·null이면 400 INVALID_INPUT(field workDates)이고 지원 행이 생기지 않는다")
  void emptyWorkDatesIsInvalid(String body) throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    apply(jobId, worker, body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("필수 항목입니다. 값을 입력하거나 고르세요.")));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName(
      "[APP-01] workDates에 날짜 형식이 아닌 값이 있으면 400 INVALID_INPUT(field workDates)이고 지원 행이 생기지 않는다")
  void malformedDateIsInvalid() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));

    apply(jobId, worker, "{\"workDates\":[\"내일\"]}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains("형식이 맞지 않습니다. 값을 확인하세요.")));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 공고의 작업일이 아닌 날짜가 섞이면 400 INVALID_INPUT(field workDates)이고 지원 행이 생기지 않는다")
  void dateOutsideJobIsInvalid() throws Exception {
    LocalDate d1 = today.plusDays(2);
    long jobId = jobOf("OPEN", d1, today.plusDays(3));

    apply(jobId, worker, dates(d1, today.plusDays(9)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message")
                .value(contains("공고의 작업일이 아닌 날짜가 있습니다. 날짜를 다시 고르세요.")));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 같은 날짜가 두 번 들어 있으면 400 INVALID_INPUT(field workDates)이고 지원 행이 생기지 않는다")
  void duplicateDateIsInvalid() throws Exception {
    LocalDate d1 = today.plusDays(2);
    long jobId = jobOf("OPEN", d1, today.plusDays(3));

    apply(jobId, worker, dates(d1, d1))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("같은 날짜가 두 번 들어 있습니다. 중복을 지우세요.")));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[APP-01] 조회할 수 없는 공고에 잘못된 workDates를 보내면 404 NOT_FOUND가 먼저다 (지원 검사 1)")
  void notFoundBeforeInvalidDates() throws Exception {
    long jobId = job("HIDDEN", today.plusDays(2));

    apply(jobId, worker, dates(today.plusDays(9)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[APP-01] 조회할 수 있는 공고면 잘못된 workDates의 400이 OPEN 아님·첫 작업일 경과의 409보다 먼저다 (지원 검사 1)")
  void invalidDatesBeforeStateErrors() throws Exception {
    long closed = job("CLOSED", today.plusDays(2));
    long started = job("OPEN", today);

    for (long jobId : new long[] {closed, started}) {
      apply(jobId, worker, dates(today.plusDays(9)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
          .andExpect(
              jsonPath("$.fieldErrors[*].message")
                  .value(contains("공고의 작업일이 아닌 날짜가 있습니다. 날짜를 다시 고르세요.")));
    }
  }

  @Test
  @DisplayName("[APP-01] (E-27) 첫날이 가득 차고 둘째 날은 비어 OPEN인 공고에서 첫날을 골라 지원해도 201 APPLIED다")
  void appliesToFullDate() throws Exception {
    LocalDate d1 = today.plusDays(2);
    LocalDate d2 = today.plusDays(3);
    long jobId = jobOf("OPEN", d1, d2);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        jobId,
        d1);

    apply(jobId, worker, dates(d1))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("APPLIED"))
        .andExpect(jsonPath("$.workDates").value(contains(d1.toString())));
  }

  @Test
  @DisplayName("[APP-01] (D230) 진행 중 지원이 있는 작업자가 다른 날짜를 골라 다시 지원하면 409 DUPLICATE다")
  void otherDatesWhileActiveIsDuplicate() throws Exception {
    LocalDate d1 = today.plusDays(2);
    LocalDate d2 = today.plusDays(3);
    long jobId = jobOf("OPEN", d1, d2);
    apply(jobId, worker, dates(d1)).andExpect(status().isCreated());

    apply(jobId, worker, dates(d2))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[APP-01] (E-06) 첫 번째 지원을 작업자가 취소한 뒤 다른 날짜로 다시 지원하면 201이고 두 지원의 workDates가 각자 자기 날짜다")
  void reapplyWithOtherDatesAfterCancel() throws Exception {
    LocalDate d1 = today.plusDays(2);
    LocalDate d2 = today.plusDays(3);
    long jobId = jobOf("OPEN", d1, d2);
    long first = ApplicationFixture.insert(jdbc, jobId, workerId, "CANCELED", List.of(d1));

    apply(jobId, worker, dates(d2))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.workDates").value(contains(d2.toString())));

    mockMvc
        .perform(get("/api/applications/mine").session(worker))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[?(@.id==%d)].workDates[0]".formatted(first)).value(d1.toString()))
        .andExpect(
            jsonPath("$.content[?(@.id!=%d)].workDates[0]".formatted(first)).value(d2.toString()));
  }

  @Test
  @DisplayName("[APP-01] 날짜가 다른 지원 2건이 있으면 내 지원 목록과 지원자 목록의 항목마다 workDates가 그 지원의 날짜다")
  void listsShowOwnWorkDates() throws Exception {
    LocalDate d1 = today.plusDays(2);
    LocalDate d2 = today.plusDays(3);
    long jobId = jobOf("OPEN", d1, d2);
    long other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    long mine = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED", List.of(d1));
    long theirs = ApplicationFixture.insert(jdbc, jobId, other, "APPLIED", List.of(d1, d2));

    mockMvc
        .perform(get("/api/applications/mine").session(worker))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[?(@.id==%d)].workDates[*]".formatted(mine))
                .value(contains(d1.toString())));
    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[?(@.id==%d)].workDates[*]".formatted(mine))
                .value(contains(d1.toString())))
        .andExpect(
            jsonPath("$.content[?(@.id==%d)].workDates[*]".formatted(theirs))
                .value(contains(d1.toString(), d2.toString())));
  }

  @Test
  @DisplayName("[APP-01] 같은 공고에 하루 세 번까지 지원하고 네 번째는 429 DAILY_LIMIT이며 지원과 알림이 늘지 않는다")
  void fourthApplicationOfDayIsDailyLimit() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    for (int i = 0; i < 3; i++) {
      apply(jobId, worker).andExpect(status().isCreated());
      jdbc.update(
          "UPDATE job_application SET status = 'CANCELED', canceled_by = 'APPLICANT', canceled_at = ? WHERE job_post_id = ?",
          NOW_KST,
          jobId);
    }

    apply(jobId, worker)
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("DAILY_LIMIT"))
        .andExpect(jsonPath("$.message").value("이 공고에는 오늘 더 지원할 수 없습니다. 내일 다시 지원하세요."));

    assertThat(countOf(jobId)).isEqualTo(3);
    assertThat(receivedNotices()).isEqualTo(3);
  }

  @Test
  @DisplayName("[APP-01] 어제 한 지원과 다른 공고, 다른 작업자의 지원은 하루 지원 횟수에 세지 않는다")
  void dailyLimitCountsOnlySameJobWorkerAndDay() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    long otherJobId = job("OPEN", today.plusDays(2));
    long otherId = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    LocalDateTime midnight = today.atStartOfDay();
    canceledAt(jobId, workerId, midnight);
    canceledAt(jobId, workerId, midnight);
    canceledAt(jobId, workerId, midnight.minusSeconds(1));
    canceledAt(otherJobId, workerId, midnight);
    canceledAt(jobId, otherId, midnight);

    apply(jobId, worker).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[APP-01] 오늘 0시 정각의 지원도 세어 3건이면 다음 지원은 429 DAILY_LIMIT이다")
  void dailyLimitIncludesMidnight() throws Exception {
    long jobId = job("OPEN", today.plusDays(2));
    for (int i = 0; i < 3; i++) {
      canceledAt(jobId, workerId, today.atStartOfDay());
    }

    apply(jobId, worker)
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("DAILY_LIMIT"));
  }

  private void canceledAt(long jobId, long applicantId, LocalDateTime appliedAt) {
    ApplicationFixture.insert(jdbc, jobId, applicantId, "CANCELED", appliedAt);
  }

  private int receivedNotices() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE member_id = ? AND type = 'APPLICATION_RECEIVED'",
        Integer.class,
        posterId);
  }

  private long job(String status, LocalDate firstWorkDate) {
    return JobFixture.insert(
        jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(firstWorkDate));
  }

  private int countOf(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", Integer.class, jobId);
  }

  private ResultActions apply(long jobId, MockHttpSession session) throws Exception {
    return apply(jobId, session, ApplicationFixture.applyBody(jdbc, jobId));
  }

  private ResultActions apply(long jobId, MockHttpSession session, String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/jobs/{id}/applications", jobId))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions applyWithoutBody(long jobId, MockHttpSession session) throws Exception {
    return mockMvc.perform(withToken(post("/api/jobs/{id}/applications", jobId)).session(session));
  }

  private long jobOf(String status, LocalDate... workDates) {
    return JobFixture.insert(
        jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDates));
  }

  private static String dates(LocalDate... workDates) {
    return "{\"workDates\":[%s]}"
        .formatted(
            String.join(
                ",", java.util.Arrays.stream(workDates).map(d -> "\"" + d + "\"").toList()));
  }

  private int dateRows(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_application_date d JOIN job_application a ON a.id ="
            + " d.application_id WHERE a.job_post_id = ?",
        Integer.class,
        jobId);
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
