package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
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
class JobMineApiTest extends SpyBeansIntegrationTestBase {

  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 1);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long otherId;
  private MockHttpSession poster;
  private int seq;

  @BeforeEach
  void setUp() throws Exception {
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
  }

  @Test
  @DisplayName("[JOB-01] 본인 공고 HIDDEN·CANCELED·OPEN·CLOSED 각 1건과 다른 회원 공고가 있으면 본인 공고 4건만 최신순이다")
  void mineListsOwnJobsNewestFirst() throws Exception {
    long hidden = insertAt(posterId, "HIDDEN", 1);
    long canceled = insertAt(posterId, "CANCELED", 2);
    long open = insertAt(posterId, "OPEN", 3);
    long closed = insertAt(posterId, "CLOSED", 4);
    insertAt(otherId, "OPEN", 5);

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(4))
        .andExpect(jsonPath("$.content.length()").value(4))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(contains((int) closed, (int) open, (int) canceled, (int) hidden)))
        .andExpect(jsonPath("$.content[0].workDayCount").value(1))
        .andExpect(jsonPath("$.content[0].regionName").value("경북"));
  }

  @Test
  @DisplayName("[JOB-01] 본인 공고 여러 상태에서 status=OPEN으로 조회하면 OPEN만 온다")
  void mineFiltersByStatus() throws Exception {
    insertAt(posterId, "HIDDEN", 1);
    long open = insertAt(posterId, "OPEN", 2);
    insertAt(posterId, "CLOSED", 3);

    mockMvc
        .perform(get("/api/jobs/mine").param("status", "OPEN").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) open)))
        .andExpect(jsonPath("$.content[0].status").value("OPEN"));
  }

  @Test
  @DisplayName("[JOB-01] 첫 쪽이 가득 차면 내 공고 건수는 status와 작성자 조건을 적용한 수다")
  void mineCountAppliesStatusAndPoster() throws Exception {
    insertAt(posterId, "OPEN", 1);
    insertAt(posterId, "OPEN", 2);
    insertAt(posterId, "CLOSED", 3);
    insertAt(otherId, "OPEN", 4);

    mockMvc
        .perform(get("/api/jobs/mine").param("status", "OPEN").param("size", "1").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[JOB-03] HIDDEN 공고는 내 공고 목록에 hiddenReason이 있고 editable은 false다")
  void mineShowsHiddenReason() throws Exception {
    long hidden = insertAt(posterId, "HIDDEN", 1);

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(hidden))
        .andExpect(jsonPath("$.content[0].status").value("HIDDEN"))
        .andExpect(jsonPath("$.content[0].hiddenReason").value("사진이 부족합니다."))
        .andExpect(jsonPath("$.content[0].editable").value(false));
  }

  @Test
  @DisplayName("[JOB-01] 비로그인이 내 공고를 조회하면 401 UNAUTHORIZED다")
  void mineRequiresLogin() throws Exception {
    mockMvc
        .perform(get("/api/jobs/mine"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[JOB-01] ADMIN이 내 공고를 조회하면 403 FORBIDDEN이다")
  void mineRejectsAdmin() throws Exception {
    mockMvc
        .perform(get("/api/jobs/mine").session(login("admin@farm.com")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[JOB-01] size 101로 내 공고를 조회하면 400 INVALID_INPUT이고 field size다")
  void mineRejectsOversizedPage() throws Exception {
    mockMvc
        .perform(get("/api/jobs/mine").param("size", "101").session(poster))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("size"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("페이지 크기는 1~100 사이로 입력하세요."));
  }

  @Test
  @DisplayName(
      "[JOB-01] 이틀짜리 공고에 첫날만 고른 APPLIED 2건과 이틀 모두 고른 ACCEPTED 1건이면 첫날은 수락 1·답할 지원 2, 둘째 날은 1·0이다")
  void mineCountsEachDate() throws Exception {
    LocalDate second = WORK_DATE.plusDays(1);
    long job = insertDays(1, WORK_DATE, second);
    long otherJob = insertDays(2, WORK_DATE);
    apply(job, "APPLIED", 10, WORK_DATE);
    apply(job, "APPLIED", 10, WORK_DATE);
    apply(job, "ACCEPTED", 10, WORK_DATE, second);
    JobFixture.setAcceptedCount(jdbc, job, 1);
    apply(otherJob, "APPLIED", 11, WORK_DATE);
    apply(otherJob, "REJECTED", 11, WORK_DATE);

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(otherJob))
        .andExpect(jsonPath("$.content[0].pendingCount").value(1))
        .andExpect(jsonPath("$.content[0].dateSlots.length()").value(1))
        .andExpect(jsonPath("$.content[0].dateSlots[0].pendingCount").value(1))
        .andExpect(jsonPath("$.content[1].id").value(job))
        .andExpect(jsonPath("$.content[1].pendingCount").value(2))
        .andExpect(jsonPath("$.content[1].dateSlots.length()").value(2))
        .andExpect(jsonPath("$.content[1].dateSlots[0].workDate").value(WORK_DATE.toString()))
        .andExpect(jsonPath("$.content[1].dateSlots[0].acceptedCount").value(1))
        .andExpect(jsonPath("$.content[1].dateSlots[0].remaining").value(2))
        .andExpect(jsonPath("$.content[1].dateSlots[0].pendingCount").value(2))
        .andExpect(jsonPath("$.content[1].dateSlots[1].workDate").value(second.toString()))
        .andExpect(jsonPath("$.content[1].dateSlots[1].acceptedCount").value(1))
        .andExpect(jsonPath("$.content[1].dateSlots[1].remaining").value(2))
        .andExpect(jsonPath("$.content[1].dateSlots[1].pendingCount").value(0));
  }

  @Test
  @DisplayName("[JOB-01] 응답 기한이 다른 지원 둘과 대기 지원이 있으면 nextResponseDeadline은 이른 쪽이고 대기 지원은 세지 않는다")
  void mineDeadlineIgnoresWaiting() throws Exception {
    LocalDate full = WORK_DATE.plusDays(1);
    long job = insertDays(1, WORK_DATE, full);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        job,
        full);
    apply(job, "APPLIED", 5, WORK_DATE, full);
    apply(job, "APPLIED", 20, WORK_DATE);
    apply(job, "APPLIED", 10, WORK_DATE);

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].nextResponseDeadline").value("2031-03-13"))
        .andExpect(jsonPath("$.content[0].pendingCount").value(2))
        .andExpect(jsonPath("$.content[0].dateSlots[0].pendingCount").value(2))
        .andExpect(jsonPath("$.content[0].dateSlots[1].remaining").value(0))
        .andExpect(jsonPath("$.content[0].dateSlots[1].pendingCount").value(0));
  }

  @Test
  @DisplayName("[JOB-01] 답할 지원이 없는 공고는 pendingCount가 0이고 nextResponseDeadline이 null이다")
  void mineWithoutPendingApplications() throws Exception {
    insertDays(1, WORK_DATE);

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].pendingCount").value(0))
        .andExpect(jsonPath("$.content[0].dateSlots[0].pendingCount").value(0))
        .andExpect(jsonPath("$.content[0].nextResponseDeadline").value(nullValue()));
  }

  @Test
  @DisplayName("[JOB-01] 내 공고가 1건일 때와 20건일 때 쿼리 수가 같다")
  void mineQueryCountDoesNotGrow() throws Exception {
    apply(insertDays(1, WORK_DATE, WORK_DATE.plusDays(1)), "APPLIED", 10, WORK_DATE);
    long one = queriesOfMine(1);
    for (int i = 0; i < 19; i++) {
      apply(insertDays(1, WORK_DATE, WORK_DATE.plusDays(1)), "APPLIED", 10, WORK_DATE);
    }

    long twenty = queriesOfMine(20);

    assertThat(one).isPositive();
    assertThat(twenty).isEqualTo(one);
  }

  @Test
  @DisplayName("[SEK-02] 나중에 올린 공고 20건보다 먼저 시작하는 공고가 있으면 그 공고의 자리가 남은 날만 온다")
  void openDatesOfEarliestJobBeyondFirstPage() throws Exception {
    LocalDate full = WORK_DATE.plusDays(1);
    LocalDate last = WORK_DATE.plusDays(3);
    long earliest = insertDays(1, WORK_DATE, full, last);
    fillDate(earliest, full);
    for (int i = 0; i < 20; i++) {
      insertDays(2, WORK_DATE.plusDays(2));
    }

    mockMvc
        .perform(get("/api/jobs/mine/open-dates").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.jobPostId").value(earliest))
        .andExpect(jsonPath("$.jobTitle").value("사과 수확 일손"))
        .andExpect(jsonPath("$.dates").value(contains(WORK_DATE.toString(), last.toString())));
  }

  @Test
  @DisplayName("[SEK-02] 오늘 시작하거나 가려졌거나 마감했거나 모든 날이 찼거나 남이 올린 공고는 건너뛰고 다음 공고를 고른다")
  void openDatesSkipJobsThatCannotOffer() throws Exception {
    LocalDate today = LocalDate.now(clock);
    insertDays(1, today, today.plusDays(1));
    long blinded = insertDays(1, today.plusDays(1));
    jdbc.update("UPDATE job_post SET blinded_at = NOW() WHERE id = ?", blinded);
    insertAt(posterId, "CLOSED", 1);
    JobFixture.fill(jdbc, insertDays(1, today.plusDays(1)));
    JobFixture.insert(
        jdbc, otherId, "OPEN", LocalDateTime.of(2031, 3, 1, 1, 0), List.of(today.plusDays(1)));
    long next = insertDays(1, WORK_DATE.plusDays(5));

    mockMvc
        .perform(get("/api/jobs/mine/open-dates").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.jobPostId").value(next))
        .andExpect(jsonPath("$.dates").value(contains(WORK_DATE.plusDays(5).toString())));
  }

  @Test
  @DisplayName("[SEK-02] 자리가 남은 내 공고가 없으면 jobPostId가 null이고 dates가 비어 있다")
  void openDatesWithoutOpenJob() throws Exception {
    insertAt(posterId, "CLOSED", 1);

    mockMvc
        .perform(get("/api/jobs/mine/open-dates").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.jobPostId").value(nullValue()))
        .andExpect(jsonPath("$.jobTitle").value(nullValue()))
        .andExpect(jsonPath("$.dates").isEmpty());
  }

  private void fillDate(long jobId, LocalDate workDate) {
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        jobId,
        workDate);
  }

  @Test
  @DisplayName("[JOB-03] 공고 검색은 작성자 본인에게도 답할 지원 수와 날짜별 값을 주지 않는다")
  void searchHasNoPosterCounts() throws Exception {
    long job = insertDays(1, WORK_DATE);
    apply(job, "APPLIED", 10, WORK_DATE);

    mockMvc
        .perform(get("/api/jobs").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(job))
        .andExpect(jsonPath("$.content[0].dateSlots").value(nullValue()))
        .andExpect(jsonPath("$.content[0].pendingCount").value(nullValue()))
        .andExpect(jsonPath("$.content[0].nextResponseDeadline").value(nullValue()));
  }

  private long queriesOfMine(int expectedJobs) throws Exception {
    long before = questions();
    mockMvc
        .perform(get("/api/jobs/mine").param("size", "50").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(expectedJobs))
        .andExpect(jsonPath("$.content[*].pendingCount").value(everyItem(is(1))))
        .andExpect(jsonPath("$.content[*].pendingCount").value(hasSize(expectedJobs)))
        .andExpect(jsonPath("$.content[*].nextResponseDeadline").value(hasSize(expectedJobs)))
        .andExpect(jsonPath("$.content[*].nextResponseDeadline").value(everyItem(is("2031-03-13"))))
        .andExpect(jsonPath("$.content[*].dateSlots[*]").value(hasSize(expectedJobs * 2)));
    return questions() - before;
  }

  private long questions() {
    return jdbc.queryForObject(
        "SHOW SESSION STATUS LIKE 'Questions'", (rs, rowNum) -> rs.getLong(2));
  }

  private long insertDays(int hour, LocalDate... workDates) {
    return JobFixture.insert(
        jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, hour, 0), List.of(workDates));
  }

  private void apply(long jobId, String status, int appliedDay, LocalDate... workDates) {
    long workerId = MemberFixture.insertCounterpart(jdbc, "worker-" + (++seq) + "@farm.com");
    ApplicationFixture.insert(
        jdbc,
        jobId,
        workerId,
        status,
        LocalDateTime.of(2031, 3, appliedDay, 9, 0),
        List.of(workDates));
  }

  private long insertAt(long owner, String status, int hour) {
    return JobFixture.insert(
        jdbc, owner, status, LocalDateTime.of(2031, 3, 1, hour, 0), List.of(WORK_DATE));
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
