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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
  private static final String ANSWER = "네, 창고 앞 공터에 세우시면 됩니다.";
  private static final String ANSWER_LENGTH_MESSAGE = "답변은 2~500자로 입력하세요.";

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
  @DisplayName("[JOB-06] 첫 쪽이 가득 차면 문의 건수는 공고 조건을 적용한 수다")
  void listCountAppliesJob() throws Exception {
    long jobId = job("OPEN");
    long otherJobId = job("OPEN");
    question(jobId, askerId, LocalDateTime.of(2031, 3, 10, 9, 0));
    question(jobId, otherId, LocalDateTime.of(2031, 3, 10, 10, 0));
    question(otherJobId, askerId, LocalDateTime.of(2031, 3, 10, 11, 0));

    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId).param("size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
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
  @DisplayName("[JOB-06] HIDDEN 공고에 작성자가 아닌 회원이 목록 조회와 문의 등록을 하면 둘 다 404 NOT_FOUND다")
  void pendingJobIsNotFoundForStranger() throws Exception {
    long jobId = job("HIDDEN");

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
  @DisplayName("[JOB-06] 문의만 있는 OPEN 공고의 제목을 구인자가 고치면 200이고 OPEN을 유지한다 (E-18)")
  void editingJobWithOnlyQuestionsStaysOpen() throws Exception {
    long jobId = job("OPEN");
    question(jobId, askerId, NOW_KST.minusDays(1));

    mockMvc
        .perform(
            withToken(patch("/api/jobs/{id}", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"사과 수확 일손 다시 구합니다\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"));

    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("OPEN");
  }

  @Test
  @DisplayName(
      "[JOB-07] 답변이 없는 문의에 구인자가 answer와 함께 답변하면 200이고 answer와 answeredAt이 채워지며 문의 목록에도 보인다")
  void posterAnswersQuestion() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

    answer(jobId, questionId, poster, ANSWER)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(questionId))
        .andExpect(jsonPath("$.jobPostId").value(jobId))
        .andExpect(jsonPath("$.asker.id").value(askerId))
        .andExpect(jsonPath("$.content").value(CONTENT))
        .andExpect(jsonPath("$.answer").value(ANSWER))
        .andExpect(jsonPath("$.answeredAt").value("2031-04-01T12:00:00+09:00"))
        .andExpect(jsonPath("$.deletable").value(false));

    mockMvc
        .perform(get("/api/jobs/{id}/questions", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(questionId))
        .andExpect(jsonPath("$.content[0].answer").value(ANSWER))
        .andExpect(jsonPath("$.content[0].answeredAt").value("2031-04-01T12:00:00+09:00"));
  }

  @Test
  @DisplayName("[JOB-07] 답변이 있는 문의에 구인자가 다시 답변하면 200이고 answer와 answeredAt이 새 값이다 (E-18)")
  void posterOverwritesAnswer() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(3));
    JobQuestionFixture.answer(jdbc, questionId, NOW_KST.minusDays(2));

    answer(jobId, questionId, poster, ANSWER)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.answer").value(ANSWER))
        .andExpect(jsonPath("$.answeredAt").value("2031-04-01T12:00:00+09:00"));

    assertThat(answerOf(questionId)).isEqualTo(ANSWER);
    assertThat(
            jdbc.queryForObject(
                "SELECT answered_at FROM job_question WHERE id = ?",
                LocalDateTime.class,
                questionId))
        .isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[JOB-07] CLOSED, CANCELED 공고의 문의에 구인자가 답변하면 각각 200이다 (E-18)")
  void posterAnswersOnClosedAndCanceledJobs() throws Exception {
    for (String status : List.of("CLOSED", "CANCELED")) {
      long jobId = job(status);
      long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

      answer(jobId, questionId, poster, ANSWER)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.answer").value(ANSWER));

      assertThat(answerOf(questionId)).isEqualTo(ANSWER);
    }
  }

  @Test
  @DisplayName("[JOB-07] 조회할 수 있는 다른 회원의 공고에 답변하면 403 FORBIDDEN이고 답변이 바뀌지 않는다")
  void strangerCannotAnswer() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

    answer(jobId, questionId, other, ANSWER)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(answerOf(questionId)).isNull();
  }

  @Test
  @DisplayName("[JOB-07] 질문자 본인이 자기 문의에 답변을 호출하면 403 FORBIDDEN이다")
  void askerCannotAnswerOwnQuestion() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

    answer(jobId, questionId, asker, ANSWER)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(answerOf(questionId)).isNull();
  }

  @Test
  @DisplayName("[JOB-07] 작성자가 SUSPENDED라 조회할 수 없는 공고에 다른 회원이 답변하면 404 NOT_FOUND다")
  void strangerAnswerOnSuspendedPosterJobIsNotFound() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    answer(jobId, questionId, other, ANSWER)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(answerOf(questionId)).isNull();
  }

  @Test
  @DisplayName("[JOB-07] 내 공고 경로에 다른 공고의 questionId나 없는 questionId로 답변하면 각각 404 NOT_FOUND다")
  void questionOfOtherJobCannotBeAnswered() throws Exception {
    long jobId = job("OPEN");
    long otherJobId =
        JobFixture.insert(
            jdbc, otherId, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today.plusDays(3)));
    long questionId = question(otherJobId, askerId, NOW_KST.minusDays(1));

    answer(jobId, questionId, poster, ANSWER)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    answer(jobId, 999_999L, poster, ANSWER)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(answerOf(questionId)).isNull();
  }

  @Test
  @DisplayName("[JOB-07] answer가 1자이면 400 INVALID_INPUT, field answer이고 길이 문구다")
  void oneCharAnswerIsInvalid() throws Exception {
    assertInvalidAnswer("가", ANSWER_LENGTH_MESSAGE);
  }

  @Test
  @DisplayName("[JOB-07] answer가 501자이면 400 INVALID_INPUT, field answer이고 길이 문구다")
  void tooLongAnswerIsInvalid() throws Exception {
    assertInvalidAnswer("가".repeat(501), ANSWER_LENGTH_MESSAGE);
  }

  @Test
  @DisplayName("[JOB-07] answer가 공백만 있으면 400 INVALID_INPUT, field answer이고 필수 문구다")
  void blankAnswerIsRequired() throws Exception {
    assertInvalidAnswer("   ", REQUIRED);
  }

  @Test
  @DisplayName("[JOB-07] ADMIN이 답변하면 403 FORBIDDEN이다")
  void adminCannotAnswer() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

    answer(jobId, questionId, admin, ANSWER)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(answerOf(questionId)).isNull();
  }

  @Test
  @DisplayName("[JOB-07] 구인자가 답변한 뒤 질문자가 문의를 지우면 409 INVALID_STATE이고 문의가 남는다")
  void askerCannotDeleteAfterAnswer() throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

    answer(jobId, questionId, poster, ANSWER).andExpect(status().isOk());
    remove(jobId, questionId, asker)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(countOf(jobId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[JOB-07] answer IS NULL 조건 UPDATE는 답변이 없는 문의에서 1행, 답변이 있는 문의에서 0행을 바꾼다")
  void conditionalAnswerUpdateTouchesOnlyUnanswered() {
    long jobId = job("OPEN");
    long unanswered = question(jobId, askerId, NOW_KST.minusDays(2));
    long answered = question(jobId, otherId, NOW_KST.minusDays(1));
    JobQuestionFixture.answer(jdbc, answered, NOW_KST.minusDays(1));

    assertThat(questionMapper.answerIfUnanswered(unanswered, ANSWER, NOW_KST)).isEqualTo(1);
    assertThat(questionMapper.answerIfUnanswered(answered, ANSWER, NOW_KST)).isZero();

    assertThat(answerOf(unanswered)).isEqualTo(ANSWER);
    assertThat(answerOf(answered)).isEqualTo("네, 공터에 주차할 수 있습니다.");
  }

  private void assertInvalidAnswer(String answer, String message) throws Exception {
    long jobId = job("OPEN");
    long questionId = question(jobId, askerId, NOW_KST.minusDays(1));

    answer(jobId, questionId, poster, answer)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("answer"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));

    assertThat(answerOf(questionId)).isNull();
  }

  private String answerOf(long questionId) {
    return jdbc.queryForObject(
        "SELECT answer FROM job_question WHERE id = ?", String.class, questionId);
  }

  private ResultActions answer(long jobId, long questionId, MockHttpSession session, String answer)
      throws Exception {
    return mockMvc.perform(
        withToken(put("/api/jobs/{id}/questions/{questionId}/answer", jobId, questionId))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"answer\":\"%s\"}".formatted(answer)));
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

  @Test
  @DisplayName("[JOB-06] 오늘 0시 이후 여러 공고에 남긴 문의가 30건이면 다음 문의는 429 DAILY_LIMIT이고 문의가 늘지 않는다")
  void dailyQuestionLimitRejects() throws Exception {
    for (int i = 0; i < 6; i++) {
      long other = job("OPEN");
      for (int j = 0; j < 5; j++) {
        question(other, askerId, today.atStartOfDay());
      }
    }
    long jobId = job("OPEN");

    ask(jobId, asker, CONTENT)
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("DAILY_LIMIT"));

    assertThat(countOf(jobId)).isZero();
  }

  @Test
  @DisplayName("[JOB-06] 오늘 남긴 문의 29건과 어제 23:59:59에 남긴 문의, 다른 회원의 오늘 문의가 있으면 문의는 201이다")
  void dailyQuestionLimitCountsOnlyTodayOfAsker() throws Exception {
    for (int i = 0; i < 6; i++) {
      long other = job("OPEN");
      for (int j = 0; j < 5; j++) {
        question(other, j == 0 && i == 0 ? otherId : askerId, today.atStartOfDay());
      }
    }
    question(job("OPEN"), askerId, today.atStartOfDay().minusSeconds(1));
    long jobId = job("OPEN");

    ask(jobId, asker, CONTENT).andExpect(status().isCreated());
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
