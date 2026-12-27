package com.farmlink.seeker;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class FavoriteWorkerOfferApiTest extends JobOfferApiBase {

  private static final String WORKER_NOT_ACTIVE = "지금은 제안을 받을 수 없는 작업자예요.";
  private static final String ALREADY_APPLIED = "이 작업자가 이미 이 공고에 지원했어요. 지원자 관리에서 수락해 주세요.";
  private static final String ALREADY_OFFERED = "이 공고로 보낸 제안이 아직 응답을 기다리고 있어요.";
  private static final String NO_REOFFER = "이 공고로는 이 작업자에게 다시 제안할 수 없어요.";
  private static final String TOO_MANY = "응답을 기다리는 제안이 많아 더 보낼 수 없어요. 지난 제안을 정리해 주세요.";

  @Test
  @DisplayName(
      "[SEK-07] 담은 ACTIVE 작업자에게 내 OPEN 공고의 작업일 일부로 제안하면 201 OFFERED이고 구직 글이 없어도 seekerPostId가 null이며 작업자에게 OFFER_RECEIVED 알림이 간다")
  void offersToFavoritedWorkerWithoutSeekerPost() throws Exception {
    favorite(posterId, workerId);
    deleteSeekerPost(postId);
    long job =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            CREATED_AT,
            List.of(TODAY.plusDays(5), TODAY.plusDays(6), TODAY.plusDays(7)));
    List<String> chosen = List.of(TODAY.plusDays(5).toString(), TODAY.plusDays(7).toString());

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(job, chosen, "함께 해요.")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("OFFERED"))
        .andExpect(jsonPath("$.seekerPostId").value(nullValue()))
        .andExpect(jsonPath("$.workDates", contains(chosen.get(0), chosen.get(1))))
        .andExpect(jsonPath("$.job.id").value(job))
        .andExpect(jsonPath("$.worker.id").value(workerId))
        .andExpect(jsonPath("$.poster").value(nullValue()));

    assertThat(
            jdbc.queryForObject(
                "SELECT seeker_post_id FROM job_offer WHERE job_post_id = ?", Long.class, job))
        .isNull();
    assertThat(offerCount(job, "OFFERED")).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_offer_date d JOIN job_offer o ON o.id = d.offer_id"
                    + " WHERE o.job_post_id = ?",
                Integer.class,
                job))
        .isEqualTo(2);
    assertThat(notificationCount(workerId, "OFFER_RECEIVED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-07] 담은 작업자에게 구직 글이 있어도 다시 부르기 제안은 201이고 seekerPostId가 null이다")
  void offersToFavoritedWorkerIgnoresExistingSeekerPost() throws Exception {
    favorite(posterId, workerId);

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("OFFERED"))
        .andExpect(jsonPath("$.seekerPostId").value(nullValue()));

    assertThat(
            jdbc.queryForObject(
                "SELECT seeker_post_id FROM job_offer WHERE job_post_id = ?", Long.class, jobId))
        .isNull();
    assertThat(offerCount(jobId, "OFFERED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-07] 다른 구인자만 담은 작업자에게 제안하면 404 NOT_FOUND이고 제안 행이 없다")
  void notFavoritedWorkerIsNotFound() throws Exception {
    favorite(otherId, workerId);

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] 관리자가 다시 부르기 제안을 보내면 403 FORBIDDEN이고 제안 행이 없다")
  void adminIsForbidden() throws Exception {
    favorite(posterId, workerId);

    mockMvc
        .perform(favoriteOfferRequest(admin, workerId, offerBody(jobId)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] jobPostId가 없으면 400 INVALID_INPUT(field jobPostId) 하나이고 제안 행이 없다")
  void missingJobPostIdIsInvalidInput() throws Exception {
    favorite(posterId, workerId);

    mockMvc
        .perform(
            favoriteOfferRequest(
                poster, workerId, "{\"workDates\":[\"%s\"]}".formatted(TODAY.plusDays(5))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(1)))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("jobPostId")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("필수 항목입니다. 값을 입력하거나 고르세요.")));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] 담은 뒤 정지한 작업자에게 제안하면 409 INVALID_STATE이고 작업자 안내 message이며 제안 행이 없다")
  void suspendedWorkerIsInvalidState() throws Exception {
    favorite(posterId, workerId);
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", workerId);

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(WORKER_NOT_ACTIVE));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] 담은 뒤 탈퇴한 작업자에게 제안하면 409 INVALID_STATE이고 작업자 안내 message이며 제안 행이 없다")
  void withdrawnWorkerIsInvalidState() throws Exception {
    favorite(posterId, workerId);
    jdbc.update("UPDATE member SET status = 'WITHDRAWN', name = '탈퇴회원' WHERE id = ?", workerId);

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(WORKER_NOT_ACTIVE));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] 담은 작업자에게 내 것이 아닌 OPEN 공고로 제안하면 403 FORBIDDEN이고 제안 행이 없다")
  void othersJobIsForbidden() throws Exception {
    favorite(posterId, workerId);
    long othersJob = openJob(otherId);

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(othersJob)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(offerCount(othersJob, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] 담은 작업자에게 없는 공고로 제안하면 404 NOT_FOUND이고 제안 행이 없다")
  void missingJobIsNotFound() throws Exception {
    favorite(posterId, workerId);

    mockMvc
        .perform(
            favoriteOfferRequest(
                workerId, offerBody(987654321L, List.of(TODAY.plusDays(5).toString()), null)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(offerCount(987654321L, "OFFERED")).isZero();
  }

  @Test
  @DisplayName(
      "[SEK-07] 담은 작업자에게 공고의 작업일이 아닌 날짜로 제안하면 400 INVALID_INPUT(field workDates)이고 제안 행이 없다")
  void dateOutsideJobIsInvalid() throws Exception {
    favorite(posterId, workerId);

    mockMvc
        .perform(
            favoriteOfferRequest(
                workerId, offerBody(jobId, List.of(TODAY.plusDays(9).toString()), null)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message")
                .value(contains("공고의 작업일이 아닌 날짜가 있습니다. 날짜를 다시 고르세요.")));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] 담은 작업자와 활성 차단이 있으면 409 BLOCKED이고 차단 안내 message이며 제안 행이 없다")
  void blockedWorkerIsBlocked() throws Exception {
    favorite(posterId, workerId);
    BlockFixture.active(jdbc, posterId, workerId, adminId);

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("BLOCKED"))
        .andExpect(jsonPath("$.message").value("차단 관계인 회원에게는 제안할 수 없어요."));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] 담은 작업자에게 같은 공고의 진행 중 지원이 있으면 409 DUPLICATE이고 작업자 안내 message이며 제안 행이 없다")
  void activeApplicationIsDuplicate() throws Exception {
    favorite(posterId, workerId);
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.message").value(ALREADY_APPLIED));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName(
      "[SEK-07] 담은 작업자에게 같은 공고의 OFFERED 제안이 있으면 409 DUPLICATE이고 응답 대기 message이며 제안 행이 늘지 않는다")
  void offeredOfferIsDuplicate() throws Exception {
    favorite(posterId, workerId);
    JobOfferFixture.insert(jdbc, jobId, null, posterId, workerId, "OFFERED");

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.message").value(ALREADY_OFFERED));

    assertThat(offerCount(jobId, "OFFERED")).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[SEK-07] 담은 작업자에게 같은 공고의 REJECTED 지원이 있으면 409 INVALID_STATE이고 작업자 안내 message이며 제안 행이 없다")
  void rejectedApplicationIsInvalidState() throws Exception {
    favorite(posterId, workerId);
    ApplicationFixture.insert(jdbc, jobId, workerId, "REJECTED");

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(NO_REOFFER));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName(
      "[SEK-07] 담은 작업자에게 같은 공고의 DECLINED 제안이 있으면 409 INVALID_STATE이고 작업자 안내 message이며 제안 행이 없다")
  void declinedOfferIsInvalidState() throws Exception {
    favorite(posterId, workerId);
    JobOfferFixture.insert(jdbc, jobId, null, posterId, workerId, "DECLINED");

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(NO_REOFFER));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] 담은 작업자에게 제안할 날짜가 정원이 찬 날이면 409 HEADCOUNT_FULL이고 제안 행이 없다")
  void fullDateIsHeadcountFull() throws Exception {
    favorite(posterId, workerId);
    long job =
        JobFixture.insert(
            jdbc, posterId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5), TODAY.plusDays(6)));
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        job,
        TODAY.plusDays(5));

    mockMvc
        .perform(
            favoriteOfferRequest(
                workerId,
                offerBody(
                    job,
                    List.of(TODAY.plusDays(5).toString(), TODAY.plusDays(6).toString()),
                    null)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HEADCOUNT_FULL"));

    assertThat(offerCount(job, "OFFERED")).isZero();
  }

  @Test
  @DisplayName(
      "[SEK-07] 공고의 OFFERED 제안이 20건일 때 다시 부르기 제안은 409 INVALID_STATE이고 한도 안내 message이며 제안 행이 늘지 않는다")
  void offeredLimitIsInvalidState() throws Exception {
    favorite(posterId, workerId);
    MemberFixture.insertMany(jdbc, "cap", 20, "ACTIVE");
    List<Long> others =
        jdbc.queryForList("SELECT id FROM member WHERE email LIKE 'cap%' ORDER BY id", Long.class);
    for (long memberId : others) {
      JobOfferFixture.insert(jdbc, jobId, null, posterId, memberId, "OFFERED");
    }

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(TOO_MANY));

    assertThat(offerCount(jobId, "OFFERED")).isEqualTo(20);
  }

  @Test
  @DisplayName("[SEK-07] 담은 작업자에게 임시 가림된 내 공고로 제안하면 409 INVALID_STATE이고 제안 행이 없다")
  void blindedJobIsInvalidState() throws Exception {
    favorite(posterId, workerId);
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", CREATED_AT, jobId);

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-07] 다시 부르기로 보낸 OFFERED 제안을 작업자가 수락하면 200 ACCEPTED이고 ACCEPTED 지원과 근무가 만들어진다")
  void acceptCreatesApplicationAndSchedule() throws Exception {
    favorite(posterId, workerId);
    long offerId = createFavoriteOffer();

    mockMvc
        .perform(acceptRequest(worker, offerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(offerId))
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.seekerPostId").value(nullValue()))
        .andExpect(jsonPath("$.applicationId").isNumber());

    long applicationId =
        jdbc.queryForObject(
            "SELECT application_id FROM job_offer WHERE id = ?", Long.class, offerId);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ? AND job_post_id = ?"
                    + " AND applicant_id = ?",
                String.class,
                applicationId,
                jobId,
                workerId))
        .isEqualTo("ACCEPTED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-07] 다시 부르기로 보낸 OFFERED 제안을 작업자가 거절하면 200 DECLINED다")
  void declineIsDeclined() throws Exception {
    favorite(posterId, workerId);
    long offerId = createFavoriteOffer();

    mockMvc
        .perform(declineRequest(worker, offerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DECLINED"));
  }

  @Test
  @DisplayName("[SEK-07] 다시 부르기로 보낸 OFFERED 제안을 구인자가 철회하면 200 CANCELED(POSTER)다")
  void cancelIsCanceledByPoster() throws Exception {
    favorite(posterId, workerId);
    long offerId = createFavoriteOffer();

    mockMvc
        .perform(cancelRequest(poster, offerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.canceledBy").value("POSTER"));
  }

  @Test
  @DisplayName(
      "[SEK-07] 오늘 0시부터 구직 글과 다시 부르기로 보낸 제안이 합쳐 3건이면 다시 부르기 제안은 429 DAILY_LIMIT이고 작업자 안내 message이며 제안과 알림이 늘지 않는다")
  void dailyLimitCountsBothOfferPaths() throws Exception {
    favorite(posterId, workerId);
    JobOfferFixture.insert(
        jdbc, jobId, postId, posterId, workerId, "CANCELED", TODAY.atStartOfDay(), null);
    JobOfferFixture.insert(
        jdbc, jobId, postId, posterId, workerId, "CANCELED", TODAY.atStartOfDay(), null);
    JobOfferFixture.insert(
        jdbc, jobId, null, posterId, workerId, "CANCELED", TODAY.atStartOfDay(), null);

    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("DAILY_LIMIT"))
        .andExpect(jsonPath("$.message").value("이 공고로는 이 작업자에게 오늘 더 제안할 수 없어요. 내일 다시 제안해 주세요."));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
    assertThat(notificationCount(workerId, "OFFER_RECEIVED")).isZero();
  }

  private long createFavoriteOffer() throws Exception {
    mockMvc
        .perform(favoriteOfferRequest(workerId, offerBody(jobId)))
        .andExpect(status().isCreated());
    return jdbc.queryForObject("SELECT id FROM job_offer WHERE job_post_id = ?", Long.class, jobId);
  }

  private void favorite(long poster, long worker) {
    jdbc.update(
        "INSERT INTO favorite_worker (poster_id, worker_id, created_at) VALUES (?, ?, ?)",
        poster,
        worker,
        CREATED_AT);
  }

  private void deleteSeekerPost(long id) {
    jdbc.update("DELETE FROM seeker_post_date WHERE seeker_post_id = ?", id);
    jdbc.update("DELETE FROM seeker_post WHERE id = ?", id);
  }

  private MockHttpServletRequestBuilder favoriteOfferRequest(
      MockHttpSession session, long workerId, String body) {
    return withToken(post("/api/favorite-workers/{workerId}/offers", workerId))
        .session(session)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private MockHttpServletRequestBuilder favoriteOfferRequest(long workerId, String body) {
    return favoriteOfferRequest(poster, workerId, body);
  }
}
