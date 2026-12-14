package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.util.Map;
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
class AdminMemberSuspendApplicationsApiTest extends IntegrationTestBase {

  private static final String REASON = "허위 정보로 가입한 사실이 확인됨";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long targetId;
  private long otherId;
  private long thirdId;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    targetId = MemberFixture.insert(jdbc, encoder, "target@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    thirdId = MemberFixture.insert(jdbc, encoder, "third@farm.com", "USER", "ACTIVE");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName(
      "[MEM-06] (E-05) 정지 대상이 작업자로 낸 APPLIED 지원 2건은 정지 뒤 CANCELED(SYSTEM)이고 cancel_reason은 null이다")
  void cancelsAppliedAsWorker() throws Exception {
    long a = ApplicationFixture.insert(jdbc, openJobOf(otherId), targetId, "APPLIED");
    long b = ApplicationFixture.insert(jdbc, openJobOf(thirdId), targetId, "APPLIED");

    suspend(targetId).andExpect(status().isOk());

    for (long id : new long[] {a, b}) {
      assertThat(row(id))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM")
          .containsEntry("cancel_reason", null);
      assertThat(row(id).get("canceled_at")).isNotNull();
    }
  }

  @Test
  @DisplayName("[MEM-06] (E-05) 정지 대상 공고에 다른 작업자가 낸 APPLIED 지원 2건은 정지 뒤 CANCELED(SYSTEM)이다")
  void cancelsAppliedOnTargetJobs() throws Exception {
    long job = openJobOf(targetId);
    long a = ApplicationFixture.insert(jdbc, job, otherId, "APPLIED");
    long b = ApplicationFixture.insert(jdbc, job, thirdId, "APPLIED");

    suspend(targetId).andExpect(status().isOk());

    for (long id : new long[] {a, b}) {
      assertThat(row(id))
          .containsEntry("status", "CANCELED")
          .containsEntry("canceled_by", "SYSTEM")
          .containsEntry("cancel_reason", null);
    }
  }

  @Test
  @DisplayName(
      "[MEM-06] (E-05) 정지 대상의 ACCEPTED 지원과 정지 대상 공고의 ACCEPTED 지원은 ACCEPTED로 남고 accepted_count도 그대로다")
  void keepsAccepted() throws Exception {
    long ownJob = openJobOf(targetId);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", ownJob);
    long othersJob = openJobOf(otherId);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", othersJob);
    long onOwnJob = ApplicationFixture.insert(jdbc, ownJob, thirdId, "ACCEPTED");
    long asWorker = ApplicationFixture.insert(jdbc, othersJob, targetId, "ACCEPTED");

    suspend(targetId).andExpect(status().isOk());

    assertThat(row(onOwnJob)).containsEntry("status", "ACCEPTED");
    assertThat(row(asWorker)).containsEntry("status", "ACCEPTED");
    assertThat(acceptedCount(ownJob)).isEqualTo(1);
    assertThat(acceptedCount(othersJob)).isEqualTo(1);
  }

  @Test
  @DisplayName("[MEM-06] (E-05) 정지 대상의 OPEN 공고는 정지 뒤 status가 OPEN 그대로이고 검색 결과에서 빠진다")
  void jobStaysOpenButLeavesSearch() throws Exception {
    long job = openJobOf(targetId);

    suspend(targetId).andExpect(status().isOk());

    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, job))
        .isEqualTo("OPEN");
    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(empty()));
  }

  @Test
  @DisplayName("[MEM-06] (E-05) 정지된 회원을 해제하면 그 OPEN 공고가 다시 검색되고 상세가 200이다")
  void resumeBringsJobBack() throws Exception {
    long job = openJobOf(targetId);
    suspend(targetId).andExpect(status().isOk());

    act("resume", targetId).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) job)));
    mockMvc.perform(get("/api/jobs/{id}", job)).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-06] (E-05) 정지된 구인자의 OPEN 공고에 다른 작업자가 지원하면 404 NOT_FOUND다")
  void applyToSuspendedPosterJobIsNotFound() throws Exception {
    long job = openJobOf(targetId);
    suspend(targetId).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/applications", job))
                .contentType(MediaType.APPLICATION_JSON)
                .content(ApplicationFixture.applyBody(jdbc, job))
                .session(login("other@farm.com")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[MEM-06] 정지 대상과 무관한 다른 회원의 APPLIED 지원은 정지 뒤에도 APPLIED이고 canceled_at이 비어 있다")
  void leavesUnrelatedApplied() throws Exception {
    long unrelated = ApplicationFixture.insert(jdbc, openJobOf(otherId), thirdId, "APPLIED");
    openJobOf(targetId);

    suspend(targetId).andExpect(status().isOk());

    assertThat(row(unrelated))
        .containsEntry("status", "APPLIED")
        .containsEntry("canceled_by", null)
        .containsEntry("canceled_at", null);
  }

  private long openJobOf(long posterId) {
    return JobFixture.insert(jdbc, posterId, "OPEN");
  }

  private Map<String, Object> row(long id) {
    return jdbc.queryForMap(
        "SELECT status, canceled_by, canceled_at, cancel_reason FROM job_application WHERE id = ?",
        id);
  }

  private int acceptedCount(long jobId) {
    return jdbc.queryForObject(
        "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?",
        Integer.class,
        jobId);
  }

  private ResultActions suspend(long id) throws Exception {
    return act("suspend", id);
  }

  private ResultActions act(String action, long id) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members/" + id + "/" + action))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\":\"" + REASON + "\"}"));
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
