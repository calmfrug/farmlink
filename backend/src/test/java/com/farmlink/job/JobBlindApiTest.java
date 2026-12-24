package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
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

@Transactional
class JobBlindApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime CREATED = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDateTime BLINDED = LocalDateTime.of(2031, 3, 31, 10, 0, 0);
  private static final LocalDate D1 = LocalDate.of(2031, 4, 3);
  private static final LocalDate D2 = LocalDate.of(2031, 4, 4);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long appliedId;
  private long acceptedId;
  private long canceledId;
  private long strangerId;
  private long offeredSeekerId;
  private long declinedSeekerId;
  private MockHttpSession poster;
  private MockHttpSession admin;
  private MockHttpSession applied;
  private MockHttpSession accepted;
  private MockHttpSession canceled;
  private MockHttpSession stranger;
  private MockHttpSession offeredSeeker;
  private MockHttpSession declinedSeeker;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = member("poster");
    member("admin", "ADMIN");
    appliedId = member("applied");
    acceptedId = member("accepted");
    canceledId = member("canceled");
    strangerId = member("stranger");
    offeredSeekerId = member("offered");
    declinedSeekerId = member("declined");
    poster = login("poster");
    admin = login("admin");
    applied = login("applied");
    accepted = login("accepted");
    canceled = login("canceled");
    stranger = login("stranger");
    offeredSeeker = login("offered");
    declinedSeeker = login("declined");
  }

  @Test
  @DisplayName("[RPT-08] 가려진 OPEN 공고는 GET /api/jobs 검색 결과와 totalElements에 없고 반경 검색에도 없다")
  void blindedJobIsNotSearched() throws Exception {
    long shown = job("OPEN");
    long blinded = blindedJob("OPEN");
    jdbc.update("UPDATE job_post SET latitude = 36.5, longitude = 128.0");

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(shown));
    mockMvc
        .perform(
            get("/api/jobs")
                .param("lat", "36.5")
                .param("lng", "128.0")
                .param("radiusKm", "10")
                .session(stranger))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(shown));
    assertThat(blinded).isNotEqualTo(shown);
  }

  @Test
  @DisplayName("[RPT-08] 첫 쪽이 가득 차 건수 쿼리가 실행돼도 가려진 공고는 totalElements에서 빠진다")
  void blindedJobIsNotCountedWhenFirstPageIsFull() throws Exception {
    job("OPEN");
    job("OPEN");
    blindedJob("OPEN");

    mockMvc
        .perform(get("/api/jobs").param("size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.totalCapped").value(false));
  }

  @Test
  @DisplayName(
      "[RPT-08] 가려진 공고의 상세는 지원 이력이 없는 회원과 비로그인에게 404이고 작성자·관리자·APPLIED·ACCEPTED 작업자·OFFERED 구직자에게는 200이며 blindedAt이 있다")
  void detailVisibleToPartiesOnly() throws Exception {
    long jobId = blindedJob("OPEN");
    ApplicationFixture.insert(jdbc, jobId, appliedId, "APPLIED");
    acceptedOn(jobId, acceptedId);
    offer(jobId, offeredSeekerId, "OFFERED");

    detail(jobId, null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    detail(jobId, stranger).andExpect(status().isNotFound());
    for (MockHttpSession viewer : List.of(poster, admin, applied, accepted, offeredSeeker)) {
      detail(jobId, viewer)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.blindedAt").value("2031-03-31T10:00:00+09:00"));
    }
  }

  @Test
  @DisplayName("[RPT-08] 가려진 공고에 CANCELED 지원만 있는 작업자와 DECLINED 제안만 있는 구직자의 상세 조회는 404 NOT_FOUND다")
  void endedLinksDoNotGrantAccess() throws Exception {
    long jobId = blindedJob("OPEN");
    ApplicationFixture.insert(jdbc, jobId, canceledId, "CANCELED");
    offer(jobId, declinedSeekerId, "DECLINED");

    detail(jobId, canceled).andExpect(status().isNotFound());
    detail(jobId, declinedSeeker).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("[RPT-08] 가려진 공고에 지원 이력이 없는 회원이 지원·문의 등록·사진 조회를 하면 각각 404이고 지원·문의 행이 생기지 않는다")
  void strangerCannotApplyAskOrOpenPhoto() throws Exception {
    long jobId = blindedJob("OPEN");
    long fileId = JobFixture.insertFile(jdbc, jobId, "blind-photo");

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", jobId))
                .session(stranger)
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, jobId)))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/questions", jobId))
                .session(stranger)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"주차할 수 있나요?\"}"))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/files/{id}", fileId).session(stranger))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get("/api/files/{id}/thumbnail", fileId).session(stranger))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(count("job_application")).isZero();
    assertThat(count("job_question")).isZero();
  }

  @Test
  @DisplayName(
      "[RPT-08] 가려진 공고의 APPLIED 지원을 구인자가 수락하면 200이고 근무가 생기며 ACCEPTED 지원 취소는 자동 승계가 그대로 일어난다")
  void existingApplicationsKeepFlowing() throws Exception {
    long jobId = blindedJob("OPEN");
    jdbc.update("UPDATE job_post SET headcount = 1 WHERE id = ?", jobId);
    long first = acceptedOn(jobId, acceptedId);
    long waiting = ApplicationFixture.insert(jdbc, jobId, appliedId, "APPLIED", List.of(D1, D2));

    mockMvc
        .perform(withToken(post("/api/applications/{id}/cancel", first)).session(accepted))
        .andExpect(status().isOk());

    assertThat(statusOf(waiting)).isEqualTo("ACCEPTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
                Integer.class,
                waiting))
        .isEqualTo(2);
  }

  @Test
  @DisplayName("[RPT-08] 가려진 공고의 APPLIED 지원을 구인자가 수락하면 200이고 근무가 생긴다")
  void posterAcceptsAppliedOnBlindedJob() throws Exception {
    long jobId = blindedJob("OPEN");
    long application =
        ApplicationFixture.insert(jdbc, jobId, appliedId, "APPLIED", List.of(D1, D2));

    mockMvc
        .perform(withToken(post("/api/applications/{id}/accept", application)).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
                Integer.class,
                application))
        .isEqualTo(2);
  }

  @Test
  @DisplayName("[RPT-08] 가려진 공고를 관리자가 내리면 HIDDEN이 되고 진행 중 지원이 있던 작업자의 상세 조회는 404다")
  void hiddenRuleComesFirst() throws Exception {
    long jobId = blindedJob("OPEN");
    ApplicationFixture.insert(jdbc, jobId, appliedId, "APPLIED");

    mockMvc
        .perform(
            withToken(post("/api/admin/jobs/{id}/hide", jobId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"허위 내용이 확인되었습니다.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"));

    detail(jobId, applied).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("[RPT-08] 가려진 공고의 작성자가 ACTIVE가 아니면 APPLIED 지원이 있는 작업자의 상세 조회도 404다")
  void inactivePosterComesFirst() throws Exception {
    long jobId = blindedJob("OPEN");
    ApplicationFixture.insert(jdbc, jobId, appliedId, "APPLIED");
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    detail(jobId, applied).andExpect(status().isNotFound());
  }

  private long member(String name) {
    return member(name, "USER");
  }

  private long member(String name, String type) {
    return MemberFixture.insert(jdbc, encoder, name + "@farm.com", type, "ACTIVE");
  }

  private long job(String status) {
    return JobFixture.insert(jdbc, posterId, status, CREATED, List.of(D1, D2));
  }

  private long blindedJob(String status) {
    long jobId = job(status);
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", BLINDED, jobId);
    return jobId;
  }

  private long acceptedOn(long jobId, long workerId) {
    long id = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED", List.of(D1, D2));
    for (LocalDate date : List.of(D1, D2)) {
      WorkScheduleFixture.pending(jdbc, id, workerId, date);
      jdbc.update(
          "UPDATE job_post_date SET accepted_count = accepted_count + 1"
              + " WHERE job_post_id = ? AND work_date = ?",
          jobId,
          date);
    }
    return id;
  }

  private void offer(long jobId, long seekerId, String status) {
    long post = SeekerPostFixture.insert(jdbc, seekerId, "OPEN", CREATED, List.of(D1.minusDays(1)));
    JobOfferFixture.insert(jdbc, jobId, post, posterId, seekerId, status);
  }

  private String statusOf(long applicationId) {
    return jdbc.queryForObject(
        "SELECT status FROM job_application WHERE id = ?", String.class, applicationId);
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
  }

  private ResultActions detail(long jobId, MockHttpSession session) throws Exception {
    var request = get("/api/jobs/{id}", jobId);
    return mockMvc.perform(session == null ? request : request.session(session));
  }

  private MockHttpSession login(String name) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"%s@farm.com\",\"password\":\"%s\"}"
                            .formatted(name, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
