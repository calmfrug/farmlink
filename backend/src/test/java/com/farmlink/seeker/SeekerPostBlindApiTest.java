package com.farmlink.seeker;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

class SeekerPostBlindApiTest extends JobOfferApiBase {

  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 3, 10, 12, 0, 0);
  private static final LocalDateTime BLINDED = LocalDateTime.of(2031, 3, 9, 10, 0, 0);
  private static final String BLINDED_MESSAGE =
      "\"주말 사과 수확 가능해요\" 구직 글에 신고가 접수되어 관리자가 검토하고 있습니다. 검토하는 동안 검색에 나오지 않습니다.";

  private final List<Long> reporterIds = new ArrayList<>();
  private final List<MockHttpSession> reporters = new ArrayList<>();

  @BeforeEach
  void setUpReporters() throws Exception {
    for (int i = 0; i < 3; i++) {
      String email = "reporter" + i + "@farm.com";
      reporterIds.add(MemberFixture.insert(jdbc, passwordEncoder, email, "USER", "ACTIVE"));
      reporters.add(login(email));
    }
  }

  @Test
  @DisplayName(
      "[RPT-08] OPEN 구직 글에 서로 다른 신고자 2명의 RECEIVED 글 신고가 있을 때 세 번째 신고자가 신고하면 201이고 blinded_at이 채워지며 작성자에게 SEEKER_POST_BLINDED 알림이 1건 생기고 jobPostId는 null이다")
  void thirdReportBlindsSeekerPost() throws Exception {
    ReportFixture.insertForSeekerPost(jdbc, reporterIds.get(0), workerId, postId, CREATED_AT);
    ReportFixture.insertForSeekerPost(jdbc, reporterIds.get(1), workerId, postId, CREATED_AT);

    report(reporters.get(2), postId).andExpect(status().isCreated());

    assertThat(blindedAt(postId)).isEqualTo(NOW_KST);
    assertThat(
            jdbc.queryForList(
                "SELECT message FROM notification WHERE member_id = ? AND type ="
                    + " 'SEEKER_POST_BLINDED' AND job_post_id IS NULL",
                String.class,
                workerId))
        .containsExactly(BLINDED_MESSAGE);
  }

  @Test
  @DisplayName("[RPT-08] 구직 글 신고 1건이 있을 때 두 번째 신고자가 신고하면 가려지지 않고 알림이 없다")
  void secondReportDoesNotBlind() throws Exception {
    ReportFixture.insertForSeekerPost(jdbc, reporterIds.get(0), workerId, postId, CREATED_AT);

    report(reporters.get(1), postId).andExpect(status().isCreated());

    assertThat(blindedAt(postId)).isNull();
    assertThat(notificationCount(workerId, "SEEKER_POST_BLINDED")).isZero();
  }

  @Test
  @DisplayName("[RPT-08] 가입한 지 7일이 안 되고 완료한 근무가 없는 신고자 3명의 구직 글 신고로는 가려지지 않는다")
  void newReportersDoNotBlind() throws Exception {
    reporterIds.forEach(id ->
        jdbc.update("UPDATE member SET created_at = ? WHERE id = ?", NOW_KST.minusDays(6), id));
    ReportFixture.insertForSeekerPost(jdbc, reporterIds.get(0), workerId, postId, CREATED_AT);
    ReportFixture.insertForSeekerPost(jdbc, reporterIds.get(1), workerId, postId, CREATED_AT);

    report(reporters.get(2), postId).andExpect(status().isCreated());

    assertThat(blindedAt(postId)).isNull();
    assertThat(notificationCount(workerId, "SEEKER_POST_BLINDED")).isZero();
  }

  @Test
  @DisplayName("[RPT-09] 다시 보이게 한 구직 글은 그 뒤에 처음 신고한 신고자 3명의 글 신고로 다시 가려진다")
  void clearedPostIsBlindedByNewReporters() throws Exception {
    LocalDateTime cleared = NOW_KST.minusDays(2);
    jdbc.update("UPDATE seeker_post SET blind_cleared_at = ? WHERE id = ?", cleared, postId);
    ReportFixture.insertForSeekerPost(
        jdbc, reporterIds.get(0), workerId, postId, cleared.plusSeconds(1));
    ReportFixture.insertForSeekerPost(
        jdbc, reporterIds.get(1), workerId, postId, cleared.plusSeconds(1));

    report(reporters.get(2), postId).andExpect(status().isCreated());

    assertThat(blindedAt(postId)).isEqualTo(NOW_KST);
    assertThat(notificationCount(workerId, "SEEKER_POST_BLINDED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[RPT-09] 다시 보이게 하기 전에 구직 글을 신고했던 신고자는 기각된 뒤 다시 신고해도 새 신고자로 세지 않는다")
  void earlierReporterIsNotCountedAfterClear() throws Exception {
    long admin = MemberFixture.insert(jdbc, passwordEncoder, "judge@farm.com", "ADMIN", "ACTIVE");
    LocalDateTime cleared = NOW_KST.minusDays(2);
    jdbc.update("UPDATE seeker_post SET blind_cleared_at = ? WHERE id = ?", cleared, postId);
    long dismissed =
        ReportFixture.insertProcessed(
            jdbc, reporterIds.get(0), workerId, "DISMISSED", admin, CREATED_AT, CREATED_AT);
    jdbc.update("UPDATE report SET seeker_post_id = ? WHERE id = ?", postId, dismissed);
    ReportFixture.insertForSeekerPost(
        jdbc, reporterIds.get(0), workerId, postId, cleared.plusSeconds(1));
    ReportFixture.insertForSeekerPost(
        jdbc, reporterIds.get(1), workerId, postId, cleared.plusSeconds(1));

    report(reporters.get(2), postId).andExpect(status().isCreated());

    assertThat(blindedAt(postId)).isNull();
  }

  @Test
  @DisplayName("[RPT-09] 다시 보이게 한 구직 글에서 그 전에 낸 글 신고 2건은 세지 않아 세 번째 글 신고로 가려지지 않는다")
  void clearedPostIsNotBlindedAgain() throws Exception {
    jdbc.update("UPDATE seeker_post SET blind_cleared_at = ? WHERE id = ?", CREATED_AT, postId);
    ReportFixture.insertForSeekerPost(jdbc, reporterIds.get(0), workerId, postId, CREATED_AT);
    ReportFixture.insertForSeekerPost(jdbc, reporterIds.get(1), workerId, postId, CREATED_AT);

    report(reporters.get(2), postId).andExpect(status().isCreated());

    assertThat(blindedAt(postId)).isNull();
    assertThat(notificationCount(workerId, "SEEKER_POST_BLINDED")).isZero();
  }

  @Test
  @DisplayName("[SEK-02] 가려진 구직 글은 GET /api/seeker-posts 검색 결과에 없다")
  void blindedPostIsNotSearchable() throws Exception {
    long visible = inProgressPost(otherId);
    blind(postId);

    mockMvc
        .perform(get("/api/seeker-posts").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(visible));
  }

  @Test
  @DisplayName("[SEK-02] 가려진 구직 글을 다른 회원이 상세 조회하면 404이고 작성자와 관리자는 200이며 blindedAt이 있다")
  void blindedPostDetailIsLimitedToAuthorAndAdmin() throws Exception {
    blind(postId);

    mockMvc
        .perform(get("/api/seeker-posts/{id}", postId).session(poster))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    for (MockHttpSession viewer : List.of(worker, admin)) {
      mockMvc
          .perform(get("/api/seeker-posts/{id}", postId).session(viewer))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.blindedAt").value("2031-03-09T10:00:00+09:00"));
    }
  }

  @Test
  @DisplayName(
      "[RPT-08] 가려진 구직 글로 구인자가 제안을 보내면 404 NOT_FOUND이고 제안 행이 없으며 가려지기 전에 받은 OFFERED 제안은 수락하면 200이다")
  void offerOnBlindedPostIsNotFoundButReceivedOfferIsAcceptable() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    blind(postId);
    long secondJob = openJob(posterId);

    mockMvc
        .perform(offerRequest(postId, secondJob))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(offerCount(secondJob, "OFFERED")).isZero();
    mockMvc
        .perform(acceptRequest(worker, offerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));
  }

  @Test
  @DisplayName(
      "[RPT-08] 가려진 구직 글을 다른 회원이 신고하면 400 INVALID_INPUT(field seekerPostId)이고 신고 행이 생기지 않는다")
  void blindedPostIsNotReportable() throws Exception {
    blind(postId);

    report(reporters.get(0), postId)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("seekerPostId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("선택할 수 없는 값입니다. 목록에서 다시 고르세요."));

    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM report", Integer.class)).isZero();
  }

  @Test
  @DisplayName("[RPT-08] 가려진 구직 글을 작성자가 수정하고 마감하면 200이고 blinded_at은 그대로다")
  void authorCanEditAndCloseBlindedPost() throws Exception {
    blind(postId);

    mockMvc
        .perform(
            withToken(patch("/api/seeker-posts/{id}", postId))
                .session(worker)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"수정한 제목\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("수정한 제목"));
    mockMvc
        .perform(withToken(post("/api/seeker-posts/{id}/close", postId)).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CLOSED"));

    assertThat(blindedAt(postId)).isEqualTo(BLINDED);
  }

  @Test
  @DisplayName("[NOT-02] SEEKER_POST_BLINDED 알림은 작성자의 알림 목록에서 jobPostId가 null이다")
  void blindedNotificationHasNoJob() throws Exception {
    ReportFixture.insertForSeekerPost(jdbc, reporterIds.get(0), workerId, postId, CREATED_AT);
    ReportFixture.insertForSeekerPost(jdbc, reporterIds.get(1), workerId, postId, CREATED_AT);
    report(reporters.get(2), postId).andExpect(status().isCreated());

    mockMvc
        .perform(get("/api/notifications").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].type").value("SEEKER_POST_BLINDED"))
        .andExpect(jsonPath("$.content[0].message").value(BLINDED_MESSAGE))
        .andExpect(jsonPath("$.content[0].jobPostId").value(Matchers.nullValue()));
  }

  private void blind(long id) {
    jdbc.update("UPDATE seeker_post SET blinded_at = ? WHERE id = ?", BLINDED, id);
  }

  private LocalDateTime blindedAt(long id) {
    return jdbc.queryForObject(
        "SELECT blinded_at FROM seeker_post WHERE id = ?", LocalDateTime.class, id);
  }

  private ResultActions report(MockHttpSession session, long seekerPostId) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/reports"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"targetId\":%d,\"reasonType\":\"BAD_POST\",\"content\":\"부적절한 글이라 신고합니다.\",\"seekerPostId\":%d}"
                    .formatted(workerId, seekerPostId)));
  }
}
