package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.job.mapper.JobQuestionMapper;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobQuestionFixture;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobQuestionApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final String CONTENT = "주차할 곳이 있나요?";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String LENGTH_MESSAGE = "문의 내용은 2~500자로 입력하세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired JobQuestionMapper questionMapper;

  private long posterId;
  private long askerId;
  private long otherId;
  private long adminId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession asker;
  private MockHttpSession other;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "q-poster@farm.com", "USER", "ACTIVE");
    askerId = MemberFixture.insert(jdbc, encoder, "q-asker@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, encoder, "q-other@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "q-admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("q-poster@farm.com");
    asker = login("q-asker@farm.com");
    other = login("q-other@farm.com");
    admin = login("q-admin@farm.com");
  }

  @Test
  @DisplayName(
      "[JOB-06] OPEN 공고에 다른 회원이 content와 함께 문의하면 201 JobQuestionItem이고 answer는 null, deletable은 true다")
  void createsQuestion() throws Exception {
    long jobId = job("OPEN");

    ask(jobId, asker, CONTENT)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.id").isNumber())
        .andExpect(jsonPath("$.jobPostId").value(jobId))
        .andExpect(jsonPath("$.asker.id").value(askerId))
        .andExpect(jsonPath("$.asker.name").value("김농부"))
        .andExpect(jsonPath("$.content").value(CONTENT))
        .andExpect(jsonPath("$.answer").doesNotExist())
        .andExpect(jsonPath("$.answeredAt").doesNotExist())
        .andExpect(jsonPath("$.createdAt").value("2031-04-01T12:00:00+09:00"))
        .andExpect(jsonPath("$.deletable").value(true));

    assertThat(
            jdbc.queryForObject(
                "SELECT created_at FROM job_question WHERE job_post_id = ? AND asker_id = ?",
                LocalDateTime.class,
                jobId,
                askerId))
        .isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[JOB-06] 문의가 3건인 공고를 비로그인이 조회하면 200이고 최신순이며 deletable은 모두 false다")
  void anonymousListsNewestFirst() throws Exception {
    long jobId = job("OPEN");
    long oldest = question(jobId, askerId, NOW_KST.minusDays(3));
    long newest = question(jobId, otherId, NOW_KST.minusDays(1));
    long middle = question(jobId, askerId, NOW_KST.minusDays(2));

    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id").value(contains((int) newest, (int) middle, (int) oldest)))
        .andExpect(jsonPath("$.content[*].deletable").value(everyItem(is(false))));
  }

  @Test
  @DisplayName("[JOB-06] 질문자가 탈퇴하면 목록의 asker.name이 탈퇴회원이다")
  void withdrawnAskerIsShownAsWithdrawn() throws Exception {
    long jobId = job("OPEN");
    question(jobId, askerId, NOW_KST.minusDays(1));
    jdbc.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", askerId);

    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].asker.id").value(askerId))
        .andExpect(jsonPath("$.content[0].asker.name").value("탈퇴회원"));
  }

  @Test
  @DisplayName("[JOB-06] PENDING 공고에 작성자가 아닌 회원이 목록 조회와 문의 등록을 하면 둘 다 404 NOT_FOUND다")
  void pendingJobIsNotFoundForStranger() throws Exception {
    long jobId = job("PENDING");

    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId).session(asker))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    ask(jobId, asker, CONTENT)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[JOB-06] 본인 공고에 문의하면 409 INVALID_STATE다 (E-18)")
  void ownJobIsInvalidState() throws Exception {
    long jobId = job("OPEN");

    ask(jobId, poster, CONTENT)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[JOB-06] CLOSED 공고에 문의하면 409 INVALID_STATE다 (E-18)")
  void closedJobIsInvalidState() throws Exception {
    long jobId = job("CLOSED");

    ask(jobId, asker, CONTENT)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[JOB-06] 구인자와 활성 차단이 있으면 문의는 409 BLOCKED이고 message가 문의용 문구다 (E-18)")
  void blockedAskerGetsQuestionMessage() throws Exception {
    long jobId = job("OPEN");
    BlockFixture.active(jdbc, askerId, posterId, adminId);

    ask(jobId, asker, CONTENT)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("BLOCKED"))
        .andExpect(jsonPath("$.message").value("차단 관계인 회원의 공고에는 문의할 수 없습니다."));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName(
      "[JOB-06] 한 공고에 한도(5건)만큼 문의한 회원이 또 문의하면 409 INVALID_STATE이고 하나를 지우면 다시 문의할 수 있다 (E-18)")
  void questionLimitPerAsker() throws Exception {
    long jobId = job("OPEN");
    long first = question(jobId, askerId, NOW_KST.minusDays(5));
    for (int i = 4; i >= 1; i--) {
      question(jobId, askerId, NOW_KST.minusDays(i));
    }

    ask(jobId, asker, CONTENT)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    assertThat(countOf(jobId)).isEqualTo(5);

    remove(jobId, first, asker).andExpect(status().isNoContent());
    ask(jobId, asker, CONTENT).andExpect(status().isCreated());

    assertThat(countOf(jobId)).isEqualTo(5);
  }

  @Test
  @DisplayName("[JOB-06] content가 1자이면 400 INVALID_INPUT, field content이고 길이 문구다")
  void oneCharContentIsInvalid() throws Exception {
    assertInvalidContent("가", LENGTH_MESSAGE);
  }

  @Test
  @DisplayName("[JOB-06] content가 501자이면 400 INVALID_INPUT, field content이고 길이 문구다")
  void tooLongContentIsInvalid() throws Exception {
    assertInvalidContent("가".repeat(501), LENGTH_MESSAGE);
  }

  @Test
  @DisplayName("[JOB-06] content가 공백만 있으면 400 INVALID_INPUT, field content이고 필수 문구다")
  void blankContentIsRequired() throws Exception {
    assertInvalidContent("   ", REQUIRED);
  }

  @Test
  @DisplayName("[JOB-06] ADMIN이 문의를 등록하면 403 FORBIDDEN이다")
  void adminCannotAsk() throws Exception {
    long jobId = job("OPEN");

    ask(jobId, admin, CONTENT)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[JOB-06] 답변이 없는 내 문의를 지우면 204이고 목록에서 사라진다")
  void askerDeletesUnansweredQuestion() throws Exception {
    long jobId = job("OPEN");
    long kept = question(jobId, otherId, NOW_KST.minusDays(2));
    long mine = question(jobId, askerId, NOW_KST.minusDays(1));

    remove(jobId, mine, asker).andExpect(status().isNoContent());

    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId).session(asker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].id").value(kept));
  }

  @Test
  @DisplayName("[JOB-06] 로그인한 질문자가 목록을 보면 답변이 없는 자기 문의만 deletable이 true다")
  void deletableOnlyForOwnUnansweredQuestion() throws Exception {
    long jobId = job("OPEN");
    long answered = question(jobId, askerId, NOW_KST.minusDays(3));
    JobQuestionFixture.answer(jdbc, answered, NOW_KST.minusDays(2));
    question(jobId, otherId, NOW_KST.minusDays(2));
    question(jobId, askerId, NOW_KST.minusDays(1));

    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId).session(asker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].deletable").value(contains(true, false, false)))
        .andExpect(jsonPath("$.content[2].answer").value("네, 공터에 주차할 수 있습니다."))
        .andExpect(jsonPath("$.content[2].answeredAt").value("2031-03-30T12:00:00+09:00"));
  }

  @Test
  @DisplayName("[JOB-06] 다른 회원의 문의를 지우면 403 FORBIDDEN이고 문의가 남는다")
  void otherMemberCannotDelete() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

    remove(jobId, questionId, other)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-06] 답변이 있는 내 문의를 지우면 409 INVALID_STATE이고 문의가 남는다")
  void answeredQuestionCannotBeDeletedByAsker() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(2));
    JobQuestionFixture.answer(jdbc, questionId, NOW_KST.minusDays(1));

    remove(jobId, questionId, asker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-06] 답변이 있는 문의에 조건부 DELETE를 직접 실행하면 0행이고 문의가 남는다")
  void conditionalDeleteKeepsAnsweredQuestion() {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(2));
    JobQuestionFixture.answer(jdbc, questionId, NOW_KST.minusDays(1));

    assertThat(questionMapper.deleteUnanswered(questionId)).isZero();

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-06] 다른 공고의 questionId로 지우면 404 NOT_FOUND이고 문의가 남는다")
  void questionOfOtherJobIsNotFound() throws Exception {
    long jobId = job("OPEN");
    long otherJobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

    remove(otherJobId, questionId, asker)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-06] 관리자는 답변이 있는 문의도 지워 204이고, USER가 관리자 삭제를 호출하면 403 FORBIDDEN이다")
  void adminDeletesAnsweredQuestion() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(2));
    JobQuestionFixture.answer(jdbc, questionId, NOW_KST.minusDays(1));

    adminRemove(jobId, questionId, asker)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    assertThat(countOf(jobId)).isEqualTo(1);

    adminRemove(jobId, questionId, admin).andExpect(status().isNoContent());

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[JOB-06] 관리자가 없는 questionId와 다른 공고의 questionId를 지우면 각각 404 NOT_FOUND다")
  void adminDeleteOfUnknownOrOtherJobQuestionIsNotFound() throws Exception {
    long jobId = job("OPEN");
    long otherJobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

    adminRemove(jobId, 999_999L, admin)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    adminRemove(otherJobId, questionId, admin)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-06] 문의만 있고 지원 이력이 없는 OPEN 공고를 구인자가 삭제하면 204이고 문의 행도 지워진다 (E-18)")
  void deletingJobRemovesQuestions() throws Exception {
    long jobId = job("OPEN");
    question(jobId, askerId, NOW_KST.minusDays(1));

    mockMvc
        .perform(withToken(delete("/api/jobs/{id}", jobId)).session(poster))
        .andExpect(status().isNoContent());

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[JOB-06] 문의만 있는 OPEN 공고의 제목을 구인자가 고치면 진행 중 지원이 없는 수정으로 PENDING이 된다 (E-18)")
  void editingJobWithOnlyQuestionsGoesPending() throws Exception {
    long jobId = job("OPEN");
    question(jobId, askerId, NOW_KST.minusDays(1));

    mockMvc
        .perform(
            withToken(patch("/api/jobs/{id}", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"사과 수확 일손 다시 구합니다\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING"));

    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("PENDING");
  }

  private void assertInvalidContent(String content, String message) throws Exception {
    long jobId = job("OPEN");

    ask(jobId, asker, content)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("content"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));

    assertThat(countOf(jobId)).isZero();
  }

  private long job(String status) {
    return JobFixture.insert(
        jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today.plusDays(3)));
  }

  private long question(long jobId, long memberId, LocalDateTime createdAt) {
    return JobQuestionFixture.insert(jdbc, jobId, memberId, CONTENT, createdAt);
  }

  private int countOf(long jobId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_question WHERE job_post_id = ?", Integer.class, jobId);
  }

  private ResultActions ask(long jobId, MockHttpSession session, String content) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/jobs/{id}/questions", jobId))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"content\":\"%s\"}".formatted(content)));
  }

  private ResultActions remove(long jobId, long questionId, MockHttpSession session)
      throws Exception {
    return mockMvc.perform(
        withToken(delete("/api/jobs/{id}/questions/{questionId}", jobId, questionId))
            .session(session));
  }

  private ResultActions adminRemove(long jobId, long questionId, MockHttpSession session)
      throws Exception {
    return mockMvc.perform(
        withToken(delete("/api/admin/jobs/{id}/questions/{questionId}", jobId, questionId))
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
