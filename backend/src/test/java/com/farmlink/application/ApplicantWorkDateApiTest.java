package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.validation.PeriodRules;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicantWorkDateApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate FIRST = LocalDate.of(2031, 4, 6);
  private static final LocalDate SECOND = LocalDate.of(2031, 4, 7);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long jobId;
  private MockHttpSession poster;
  private MockHttpSession stranger;
  private int seq;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    long posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "stranger@farm.com", "USER", "ACTIVE");
    poster = login("poster@farm.com");
    stranger = login("stranger@farm.com");
    jobId =
        JobFixture.insert(
            jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 20, 9, 0), List.of(FIRST, SECOND));
  }

  @Test
  @DisplayName("[APP-02] workDate를 주면 그 날짜를 고른 지원만 오고 totalElements도 그 수이며 상태 조건과 함께 쓸 수 있다")
  void filtersByWorkDate() throws Exception {
    long first = applicant("APPLIED", FIRST);
    long both = applicant("APPLIED", FIRST, SECOND);
    long second = applicant("APPLIED", SECOND);
    long rejected = applicant("REJECTED", SECOND);

    mockMvc
        .perform(applicants("workDate=" + FIRST).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) first, (int) both)));
    mockMvc
        .perform(applicants("size=1&workDate=" + SECOND).session(poster))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) both)))
        .andExpect(jsonPath("$.totalElements").value(3));
    mockMvc
        .perform(applicants("status=REJECTED&workDate=" + SECOND).session(poster))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) rejected)));
    mockMvc
        .perform(applicants("status=APPLIED&size=1&page=1&workDate=" + SECOND).session(poster))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) second)))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[APP-02] 저장할 수 없는 workDate는 400 INVALID_INPUT(workDate)이다")
  void rejectsWorkDateOutOfRange() throws Exception {
    mockMvc
        .perform(applicants("workDate=0999-01-01").session(poster))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDate")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains(PeriodRules.DATE_RANGE_MESSAGE)));
  }

  @Test
  @DisplayName("[APP-02] 공고 상세의 날짜별 답할 지원 수는 구인자에게만 오고 마감한 날짜가 든 대기 지원은 세지 않는다")
  void detailCountsPendingForPosterOnly() throws Exception {
    applicant("APPLIED", FIRST);
    applicant("APPLIED", FIRST);
    applicant("APPLIED", FIRST, SECOND);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        jobId,
        SECOND);

    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dateSlots[*].pendingCount").value(contains(2, 0)));
    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(stranger))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.dateSlots[*].pendingCount").value(contains(nullValue(), nullValue())));
    mockMvc
        .perform(get("/api/jobs/{id}", jobId))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.dateSlots[*].pendingCount").value(contains(nullValue(), nullValue())));
  }

  private MockHttpServletRequestBuilder applicants(String query) {
    return get("/api/jobs/{id}/applications?" + query, jobId);
  }

  private long applicant(String status, LocalDate... workDates) {
    long id = MemberFixture.insert(jdbc, encoder, "worker" + seq++ + "@farm.com", "USER", "ACTIVE");
    return ApplicationFixture.insert(
        jdbc, jobId, id, status, LocalDateTime.of(2031, 3, 25, 9, seq), List.of(workDates));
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
