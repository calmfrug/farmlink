package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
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
class ApplicationApplyBlockApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired ReportService reportService;

  private long aId;
  private long bId;
  private long adminId;
  private LocalDate today;
  private MockHttpSession a;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    aId = MemberFixture.insert(jdbc, encoder, "ab-a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "ab-b@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "ab-admin@farm.com", "ADMIN", "ACTIVE");
    a = login("ab-a@farm.com");
  }

  @Test
  @DisplayName("[RPT-06] A와 B 사이 활성 차단이 있을 때 A가 B의 OPEN 공고에 지원하면 409 BLOCKED이고 지원 행이 없다")
  void blockedApplyIsRejected() throws Exception {
    long jobId = job(bId, today.plusDays(2));
    BlockFixture.active(jdbc, aId, bId, adminId);

    apply(jobId, a).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BLOCKED"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[RPT-06] 활성 차단이 있고 B의 OPEN 공고 첫 작업일이 오늘이면 A의 지원은 409 INVALID_STATE다(검사 5번이 6번보다 앞)")
  void dateCheckComesBeforeBlockCheck() throws Exception {
    long jobId = job(bId, today);
    BlockFixture.active(jdbc, aId, bId, adminId);

    apply(jobId, a)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName(
      "[RPT-06] A가 B의 공고에 ACCEPTED 지원을 가진 채 차단이 생기면 같은 공고에 다시 지원할 때 409 BLOCKED다(검사 6번이 7번보다 앞)")
  void blockCheckComesBeforeDuplicateCheck() throws Exception {
    long jobId = job(bId, today.plusDays(2));
    ApplicationFixture.insert(jdbc, jobId, aId, "ACCEPTED");
    BlockFixture.active(jdbc, aId, bId, adminId);

    apply(jobId, a).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BLOCKED"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[RPT-06] 차단 생성으로 CANCELED가 된 지원을 B가 수락하면 409 INVALID_STATE다")
  void acceptingCanceledBySystemIsInvalidState() throws Exception {
    long jobId = job(bId, today.plusDays(2));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, aId, "APPLIED");
    long reportId = ReportFixture.insert(jdbc, aId, bId, LocalDateTime.of(2031, 3, 30, 9, 0));
    reportService.accept(reportId, new ProcessRequest("노쇼 이력과 신고 내용이 일치해 승인합니다."), adminId);
    MockHttpSession b = login("ab-b@farm.com");

    mockMvc
        .perform(withToken(post("/api/applications/{id}/accept", applicationId)).session(b))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(
            jdbc.queryForMap(
                "SELECT status, canceled_by FROM job_application WHERE id = ?", applicationId))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isZero();
  }

  private long job(long posterId, LocalDate firstWorkDate) {
    return JobFixture.insert(
        jdbc, posterId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(firstWorkDate));
  }

  private int countOf(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", Integer.class, jobId);
  }

  private ResultActions apply(long jobId, MockHttpSession session) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/jobs/{id}/applications", jobId))
            .contentType(MediaType.APPLICATION_JSON)
            .content(ApplicationFixture.applyBody(jdbc, jobId))
            .session(session));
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
