package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class JobOfferSystemCancelApiTest extends JobOfferApiBase {

  private static final LocalDateTime CANCELED_AT = LocalDateTime.of(2031, 3, 10, 12, 0);
  private static final String SUSPEND_BODY = "{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}";

  @Test
  @DisplayName(
      "[SEK-03] (E-26) 구직자인 OFFERED 제안과 구인자인 OFFERED 제안이 있는 회원을 정지하면 두 제안은 CANCELED(SYSTEM)이고 ACCEPTED 제안과 그 지원은 그대로이며 알림이 생기지 않는다")
  void suspendCancelsOfferedBothRoles() throws Exception {
    long asWorker = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    long otherPost = inProgressPost(otherId);
    long asPoster =
        JobOfferFixture.insert(jdbc, openJob(workerId), otherPost, workerId, otherId, "OFFERED");
    long acceptedJob = openJob(posterId);
    long application = ApplicationFixture.insert(jdbc, acceptedJob, workerId, "ACCEPTED");
    long accepted =
        JobOfferFixture.insert(
            jdbc,
            acceptedJob,
            postId,
            posterId,
            workerId,
            "ACCEPTED",
            LocalDateTime.of(2031, 3, 5, 9, 0),
            application);

    suspend(workerId).andExpect(status().isOk());

    assertSystemCanceled(asWorker);
    assertSystemCanceled(asPoster);
    assertThat(offer(accepted)).containsEntry("status", "ACCEPTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, application))
        .isEqualTo("ACCEPTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id IN (?, ?, ?)",
                Integer.class,
                posterId,
                workerId,
                otherId))
        .isZero();
  }

  @Test
  @DisplayName("[SEK-03] (E-26) 회원을 정지해도 OPEN 구직 글은 OPEN으로 남고 검색·상세에서 빠지며 해제하면 다시 보인다")
  void suspendKeepsPostOpenAndHidesIt() throws Exception {
    suspend(workerId).andExpect(status().isOk());

    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM seeker_post WHERE id = ?", String.class, postId))
        .isEqualTo("OPEN");
    mockMvc
        .perform(get("/api/seeker-posts").session(other))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0));
    mockMvc
        .perform(get("/api/seeker-posts/{id}", postId).session(other))
        .andExpect(status().isNotFound());

    mockMvc
        .perform(
            withToken(post("/api/admin/members/{id}/resume", workerId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"소명이 확인되어 해제합니다.\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/api/seeker-posts").session(other))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1));
    mockMvc
        .perform(get("/api/seeker-posts/{id}", postId).session(other))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName(
      "[SEK-03] (E-26) OPEN 구직 글과 OFFERED 제안이 있는 구직자가 탈퇴하면 구직 글은 CLOSED이고 제안은 CANCELED(SYSTEM)다")
  void withdrawClosesPostAndCancelsOffer() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");

    mockMvc
        .perform(
            withToken(delete("/api/members/me"))
                .session(worker)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\"}".formatted(PASSWORD)))
        .andExpect(status().isNoContent());

    Map<String, Object> post =
        jdbc.queryForMap("SELECT status, closed_at FROM seeker_post WHERE id = ?", postId);
    assertThat(post).containsEntry("status", "CLOSED").containsEntry("closed_at", CANCELED_AT);
    assertSystemCanceled(offerId);
  }

  @Test
  @DisplayName(
      "[SEK-03] (E-26) A·B 사이의 OFFERED 제안 두 건(서로 구인자)과 A·C 사이의 제안이 있을 때 A·B 차단이 생기면 A·B 사이 제안만 CANCELED(SYSTEM)다")
  void blockCancelsOnlyBetweenPair() throws Exception {
    long postA = inProgressPost(posterId);
    long postC = inProgressPost(otherId);
    long aToB = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    long bToA =
        JobOfferFixture.insert(jdbc, openJob(workerId), postA, workerId, posterId, "OFFERED");
    long aToC =
        JobOfferFixture.insert(jdbc, openJob(posterId), postC, posterId, otherId, "OFFERED");
    long reportId = ReportFixture.insert(jdbc, posterId, workerId, CREATED_AT);

    mockMvc
        .perform(
            withToken(post("/api/admin/reports/{id}/accept", reportId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"사실을 확인했습니다.\"}"))
        .andExpect(status().isOk());

    assertSystemCanceled(aToB);
    assertSystemCanceled(bToA);
    assertThat(offer(aToC)).containsEntry("status", "OFFERED");
  }

  @Test
  @DisplayName(
      "[SEK-03] (E-26) 공고의 OFFERED 제안 두 건과 DECLINED 제안이 있을 때 구인자가 공고를 취소하면 OFFERED 두 건만 CANCELED(SYSTEM)이고 구직자에게 알림이 없다")
  void jobCancelCancelsOfferedOnly() throws Exception {
    long thirdId = MemberFixture.insert(jdbc, passwordEncoder, "third@farm.com", "USER", "ACTIVE");
    long offeredA = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    long offeredB =
        JobOfferFixture.insert(jdbc, jobId, inProgressPost(otherId), posterId, otherId, "OFFERED");
    long declined =
        JobOfferFixture.insert(jdbc, jobId, inProgressPost(thirdId), posterId, thirdId, "DECLINED");

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isOk());

    assertSystemCanceled(offeredA);
    assertSystemCanceled(offeredB);
    assertThat(offer(declined)).containsEntry("status", "DECLINED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id IN (?, ?, ?)",
                Integer.class,
                workerId,
                otherId,
                thirdId))
        .isZero();
  }

  @Test
  @DisplayName("[SEK-07] (E-26) seeker_post_id가 NULL인 OFFERED 제안의 작업자를 정지하면 CANCELED(SYSTEM)다")
  void suspendCancelsOfferWithoutSeekerPost() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, null, posterId, workerId, "OFFERED");

    suspend(workerId).andExpect(status().isOk());

    assertSystemCanceled(offerId);
  }

  @Test
  @DisplayName("[SEK-07] (E-26) seeker_post_id가 NULL인 OFFERED 제안의 작업자가 탈퇴하면 CANCELED(SYSTEM)다")
  void withdrawCancelsOfferWithoutSeekerPost() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, null, posterId, workerId, "OFFERED");

    mockMvc
        .perform(
            withToken(delete("/api/members/me"))
                .session(worker)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\"}".formatted(PASSWORD)))
        .andExpect(status().isNoContent());

    assertSystemCanceled(offerId);
  }

  @Test
  @DisplayName("[SEK-07] (E-26) seeker_post_id가 NULL인 제안의 구인자와 작업자 사이에 차단이 생기면 CANCELED(SYSTEM)다")
  void blockCancelsOfferWithoutSeekerPost() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, null, posterId, workerId, "OFFERED");
    long reportId = ReportFixture.insert(jdbc, posterId, workerId, CREATED_AT);

    mockMvc
        .perform(
            withToken(post("/api/admin/reports/{id}/accept", reportId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"사실을 확인했습니다.\"}"))
        .andExpect(status().isOk());

    assertSystemCanceled(offerId);
  }

  @Test
  @DisplayName(
      "[SEK-07] (E-26) seeker_post_id가 NULL인 OFFERED 제안이 있는 공고를 구인자가 취소하면 CANCELED(SYSTEM)다")
  void jobCancelCancelsOfferWithoutSeekerPost() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, null, posterId, workerId, "OFFERED");

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isOk());

    assertSystemCanceled(offerId);
  }

  private ResultActions suspend(long memberId) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/members/{id}/suspend", memberId))
            .session(admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(SUSPEND_BODY));
  }

  private Map<String, Object> offer(long offerId) {
    return jdbc.queryForMap(
        "SELECT status, canceled_by, canceled_at FROM job_offer WHERE id = ?", offerId);
  }

  private void assertSystemCanceled(long offerId) {
    assertThat(offer(offerId))
        .containsEntry("status", "CANCELED")
        .containsEntry("canceled_by", "SYSTEM")
        .containsEntry("canceled_at", CANCELED_AT);
  }
}
