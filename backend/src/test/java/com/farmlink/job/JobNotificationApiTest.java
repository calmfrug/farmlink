package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.JobQuestionFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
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
class JobNotificationApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final String TITLE = "사과 수확 일손";
  private static final String ANSWER = "네, 창고 앞 공터에 세우시면 됩니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long askerId;
  private long adminId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession asker;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    askerId = MemberFixture.insert(jdbc, encoder, "asker@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
    asker = login("asker@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[NOT-02] PENDING 공고를 관리자가 승인하면 구인자에게 JOB_APPROVED가 한 건 생기고 message에 공고 제목이 있다")
  void approveNotifiesPoster() throws Exception {
    long jobId = job("PENDING", today.plusDays(3));

    adminAct("approve", jobId, null).andExpect(status().isOk());

    List<Map<String, Object>> rows = notifications(posterId);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0))
        .containsEntry("type", "JOB_APPROVED")
        .containsEntry("job_post_id", jobId)
        .containsEntry("application_id", null);
    assertThat((String) rows.get(0).get("message")).contains(TITLE);
    assertThat(notifications(adminId)).isEmpty();
  }

  @Test
  @DisplayName("[NOT-02] PENDING 공고를 관리자가 반려하면 구인자에게 JOB_REJECTED가 한 건 생긴다")
  void rejectNotifiesPoster() throws Exception {
    long jobId = job("PENDING", today.plusDays(3));

    adminAct("reject", jobId, "{\"reason\":\"사진이 부족합니다.\"}").andExpect(status().isOk());

    assertThat(types(posterId)).containsExactly("JOB_REJECTED");
    assertThat(notifications(posterId).get(0)).containsEntry("job_post_id", jobId);
    assertThat(notifications(adminId)).isEmpty();
  }

  @Test
  @DisplayName("[NOT-02] 첫 작업일이 오늘인 PENDING 공고의 승인이 409 INVALID_STATE이면 알림이 생기지 않는다")
  void failedApproveCreatesNothing() throws Exception {
    long jobId = job("PENDING", today);

    adminAct("approve", jobId, null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(count()).isZero();
  }

  @Test
  @DisplayName("[NOT-02] OPEN 공고에 회원이 문의하면 구인자에게 QUESTION_RECEIVED가 한 건 생긴다")
  void questionNotifiesPoster() throws Exception {
    long jobId = job("OPEN", today.plusDays(3));

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/questions", jobId))
                .session(asker)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"주차할 곳이 있나요?\"}"))
        .andExpect(status().isCreated());

    assertThat(types(posterId)).containsExactly("QUESTION_RECEIVED");
    assertThat(notifications(posterId).get(0)).containsEntry("job_post_id", jobId);
    assertThat(notifications(askerId)).isEmpty();
  }

  @Test
  @DisplayName("[NOT-02] 답변이 없는 문의에 구인자가 답변하면 질문자에게 QUESTION_ANSWERED가 한 건 생긴다")
  void firstAnswerNotifiesAsker() throws Exception {
    long jobId = job("OPEN", today.plusDays(3));
    long questionId = question(jobId);

    answer(jobId, questionId).andExpect(status().isOk());

    assertThat(types(askerId)).containsExactly("QUESTION_ANSWERED");
    assertThat(notifications(askerId).get(0)).containsEntry("job_post_id", jobId);
    assertThat(notifications(posterId)).isEmpty();
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 답변이 있는 문의에 구인자가 다시 답변하면 새 알림이 생기지 않는다")
  void secondAnswerCreatesNothing() throws Exception {
    long jobId = job("OPEN", today.plusDays(3));
    long questionId = question(jobId);
    JobQuestionFixture.answer(jdbc, questionId, LocalDateTime.of(2031, 3, 31, 9, 0));

    answer(jobId, questionId).andExpect(status().isOk());

    assertThat(count()).isZero();
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 문의를 관리자가 삭제하면 알림이 생기지 않는다")
  void adminDeleteCreatesNothing() throws Exception {
    long jobId = job("OPEN", today.plusDays(3));
    long questionId = question(jobId);

    mockMvc
        .perform(
            withToken(delete("/api/admin/jobs/{id}/questions/{questionId}", jobId, questionId))
                .session(admin))
        .andExpect(status().isNoContent());

    assertThat(count()).isZero();
  }

  @Test
  @DisplayName("[NOT-02] 승인 알림을 만든 뒤 구인자가 공고 제목을 수정해도 알림 목록의 message는 만들 때의 제목 그대로다")
  void messageKeepsTitleAtCreation() throws Exception {
    long jobId = job("PENDING", today.plusDays(3));
    adminAct("approve", jobId, null).andExpect(status().isOk());

    mockMvc
        .perform(
            withToken(patch("/api/jobs/{id}", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"배 수확 일손\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/api/notifications").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].type").value("JOB_APPROVED"))
        .andExpect(
            jsonPath("$.content[0].message").value("\"" + TITLE + "\" 공고가 승인되어 모집을 시작했습니다."));
  }

  private ResultActions adminAct(String action, long jobId, String body) throws Exception {
    var request =
        withToken(post("/api/admin/jobs/{id}/" + action, jobId))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON);
    return mockMvc.perform(body == null ? request : request.content(body));
  }

  private ResultActions answer(long jobId, long questionId) throws Exception {
    return mockMvc.perform(
        withToken(put("/api/jobs/{id}/questions/{questionId}/answer", jobId, questionId))
            .session(poster)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"answer\":\"" + ANSWER + "\"}"));
  }

  private long job(String status, LocalDate firstWorkDate) {
    return JobFixture.insert(
        jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(firstWorkDate));
  }

  private long question(long jobId) {
    return JobQuestionFixture.insert(
        jdbc, jobId, askerId, "주차할 곳이 있나요?", LocalDateTime.of(2031, 3, 2, 9, 0));
  }

  private List<Map<String, Object>> notifications(long memberId) {
    return jdbc.queryForList(
        "SELECT type, message, job_post_id, application_id FROM notification WHERE member_id = ?"
            + " ORDER BY id",
        memberId);
  }

  private List<String> types(long memberId) {
    return notifications(memberId).stream().map(row -> (String) row.get("type")).toList();
  }

  private int count() {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE member_id IN (?, ?, ?)",
        Integer.class,
        posterId,
        askerId,
        adminId);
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
