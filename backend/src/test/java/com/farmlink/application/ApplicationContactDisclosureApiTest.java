package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationContactDisclosureApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String POSTER_PHONE = "010-1111-2222";
  private static final String WORKER_PHONE = "010-3333-4444";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession worker;
  private MockHttpSession stranger;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "stranger@farm.com", "USER", "ACTIVE");
    setPhone(posterId, POSTER_PHONE);
    setPhone(workerId, WORKER_PHONE);
    poster = login("poster@farm.com");
    worker = login("worker@farm.com");
    stranger = login("stranger@farm.com");
  }

  @Test
  @DisplayName("[APP-06] ACCEPTED 지원을 작업자가 단건 조회하면 poster.phone이 구인자 phone이다")
  void workerSeesPosterPhoneWhenAccepted() throws Exception {
    long applicationId = application("ACCEPTED");

    view(applicationId, worker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.poster.id").value(posterId))
        .andExpect(jsonPath("$.poster.phone").value(POSTER_PHONE));
  }

  @Test
  @DisplayName("[APP-06] ACCEPTED 지원의 구인자가 지원자 목록을 조회하면 그 행의 applicant.phone이 작업자 phone이다")
  void posterSeesApplicantPhoneInListWhenAccepted() throws Exception {
    long jobId = job();
    ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");

    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].applicant.id").value(workerId))
        .andExpect(jsonPath("$.content[0].applicant.phone").value(WORKER_PHONE));
  }

  @Test
  @DisplayName("[APP-06] APPLIED 지원을 구인자가 수락하면 수락 응답의 applicant.phone이 채워져 있다")
  void acceptResponseHasApplicantPhone() throws Exception {
    long applicationId = application("APPLIED");

    mockMvc
        .perform(withToken(post("/api/applications/{id}/accept", applicationId)).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.applicant.phone").value(WORKER_PHONE));
  }

  @Test
  @DisplayName("[APP-06] APPLIED, REJECTED, NO_SHOW 지원은 작업자와 구인자 모두에게 phone이 null이다")
  void hiddenForNotAcceptedStatuses() throws Exception {
    long applied = application("APPLIED");
    long rejected = application("REJECTED");
    long noShow =
        ApplicationFixture.insertFinished(
            jdbc, job(), workerId, "NO_SHOW", LocalDateTime.of(2031, 3, 31, 18, 0));

    for (long applicationId : List.of(applied, rejected, noShow)) {
      expectPhonesHidden(applicationId);
    }
  }

  @Test
  @DisplayName(
      "[APP-06] (E-17) COMPLETED이고 정산이 UNPAID면 내 지원 목록의 poster.phone이 있고, 지급 완료 뒤 다시 조회하면 null이다")
  void completedShowsPhoneUntilPaid() throws Exception {
    long applicationId =
        ApplicationFixture.insertFinished(
            jdbc, job(), workerId, "COMPLETED", LocalDateTime.of(2031, 3, 31, 18, 0));
    SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 1, "UNPAID");

    mine()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(applicationId))
        .andExpect(jsonPath("$.content[0].poster.phone").value(POSTER_PHONE));

    jdbc.update(
        "UPDATE settlement SET status = 'PAID', paid_at = ? WHERE application_id = ?",
        LocalDateTime.of(2031, 4, 1, 11, 0),
        applicationId);

    mine()
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].poster.phone").hasJsonPath())
        .andExpect(jsonPath("$.content[0].poster.phone").value(nullValue()));
  }

  @Test
  @DisplayName("[APP-06] (E-17) 정산이 UNPAID인 CANCELED 지원은 phone이 있고, 정산이 없는 CANCELED 지원은 null이다")
  void canceledShowsPhoneOnlyWithUnpaidSettlement() throws Exception {
    long withSettlement = application("CANCELED");
    SettlementFixture.insert(jdbc, withSettlement, posterId, workerId, 120000, 1, "UNPAID");
    long withoutSettlement = application("CANCELED");

    view(withSettlement, worker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.poster.phone").value(POSTER_PHONE));
    view(withSettlement, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicant.phone").value(WORKER_PHONE));
    expectPhonesHidden(withoutSettlement);
  }

  @Test
  @DisplayName("[APP-06] ACCEPTED 지원이어도 상대 회원의 phone이 NULL이면 phone이 null이다")
  void nullWhenCounterpartHasNoPhone() throws Exception {
    long applicationId = application("ACCEPTED");
    jdbc.update("UPDATE member SET phone = NULL WHERE id IN (?, ?)", posterId, workerId);

    expectPhonesHidden(applicationId);
  }

  @Test
  @DisplayName("[APP-06] ACCEPTED 지원의 구인자가 그 작업자의 프로필과 공고 상세를 조회하면 응답 JSON에 phone 키가 없다")
  void otherResponsesHaveNoPhone() throws Exception {
    long jobId = job();
    ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");

    mockMvc
        .perform(get("/api/members/{id}/profile", workerId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$..phone").isEmpty())
        .andExpect(content().string(not(containsString(WORKER_PHONE))));
    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$..phone").isEmpty())
        .andExpect(content().string(not(containsString(POSTER_PHONE))));
  }

  @Test
  @DisplayName("[APP-06] 당사자가 아닌 회원이 ACCEPTED 지원을 단건 조회하면 403 FORBIDDEN이고 본문에 phone이 없다")
  void strangerIsForbiddenWithoutPhone() throws Exception {
    long applicationId = application("ACCEPTED");

    view(applicationId, stranger)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"))
        .andExpect(content().string(not(containsString(POSTER_PHONE))))
        .andExpect(content().string(not(containsString(WORKER_PHONE))));
  }

  private void expectPhonesHidden(long applicationId) throws Exception {
    view(applicationId, worker)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.poster.phone").hasJsonPath())
        .andExpect(jsonPath("$.poster.phone").value(nullValue()));
    view(applicationId, poster)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicant.phone").hasJsonPath())
        .andExpect(jsonPath("$.applicant.phone").value(nullValue()));
  }

  private long application(String status) {
    return ApplicationFixture.insert(jdbc, job(), workerId, status);
  }

  private long job() {
    return JobFixture.insert(
        jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today.plusDays(3)));
  }

  private void setPhone(long memberId, String phone) {
    jdbc.update("UPDATE member SET phone = ? WHERE id = ?", phone, memberId);
  }

  private ResultActions view(long applicationId, MockHttpSession session) throws Exception {
    return mockMvc.perform(get("/api/applications/{id}", applicationId).session(session));
  }

  private ResultActions mine() throws Exception {
    return mockMvc.perform(get("/api/applications/mine").session(worker));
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
