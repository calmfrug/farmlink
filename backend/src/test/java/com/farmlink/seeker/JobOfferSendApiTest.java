package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JobOfferSendApiTest extends JobOfferApiBase {

  private static final String NOT_ACCEPTING = "지금은 제안을 받지 않는 구직 글이에요.";

  @Test
  @DisplayName(
      "[SEK-03] 구인자의 OPEN 공고로 진행 중 구직 글에 제안하면 201 OFFERED이고 worker가 채워지고 poster는 null이며 OFFER_RECEIVED 알림이 한 건 생긴다")
  void offerCreatesOfferedOffer() throws Exception {
    mockMvc
        .perform(offerRequest(poster, postId, offerBody(jobId, "함께 해요.")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("OFFERED"))
        .andExpect(jsonPath("$.message").value("함께 해요."))
        .andExpect(jsonPath("$.seekerPostId").value(postId))
        .andExpect(jsonPath("$.job.id").value(jobId))
        .andExpect(jsonPath("$.worker.id").value(workerId))
        .andExpect(jsonPath("$.poster").value(nullValue()));

    assertThat(offerCount(jobId, "OFFERED")).isEqualTo(1);
    assertThat(notificationCount(workerId, "OFFER_RECEIVED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-03] 조회할 수 있는 다른 회원의 공고로 제안하면 403 FORBIDDEN이다")
  void othersViewableJobIsForbidden() throws Exception {
    long othersJob = openJob(otherId);

    mockMvc
        .perform(offerRequest(postId, othersJob))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[SEK-03] 조회할 수 없는 다른 회원의 공고나 없는 공고로 제안하면 404 NOT_FOUND다")
  void othersHiddenOrMissingJobIsNotFound() throws Exception {
    long pending = JobFixture.insert(jdbc, otherId, "HIDDEN");

    mockMvc
        .perform(offerRequest(postId, pending))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(offerRequest(poster, postId, offerBody(987654321L, List.of("2031-01-01"), null)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-03] 없는 구직 글에 제안하면 404 NOT_FOUND다")
  void missingSeekerPostIsNotFound() throws Exception {
    mockMvc
        .perform(offerRequest(987654321L, jobId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-03] HIDDEN 구직 글에 제안하면 404 NOT_FOUND다")
  void hiddenSeekerPostIsNotFound() throws Exception {
    long hidden =
        SeekerPostFixture.insert(jdbc, otherId, "HIDDEN", CREATED_AT, List.of(TODAY.plusDays(2)));

    mockMvc
        .perform(offerRequest(hidden, jobId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-03] 차단 상대의 구직 글에 제안하면 404 NOT_FOUND다")
  void blockedSeekerPostIsNotFound() throws Exception {
    BlockFixture.active(jdbc, posterId, workerId, adminId);

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-03] 내 구직 글에 내 공고로 제안하면 409 INVALID_STATE이고 message가 안내 문구다")
  void ownSeekerPostIsInvalidState() throws Exception {
    long mine = inProgressPost(posterId);

    mockMvc
        .perform(offerRequest(mine, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value("내 구직 글에는 제안할 수 없어요."));
  }

  @Test
  @DisplayName("[SEK-03] 조회된 뒤 CLOSED가 된 구직 글에 제안하면 409 INVALID_STATE이고 message가 안내 문구다")
  void closedSeekerPostIsInvalidState() throws Exception {
    long closed =
        SeekerPostFixture.insert(jdbc, workerId, "CLOSED", CREATED_AT, List.of(TODAY.plusDays(2)));
    doReturn(true).when(seekerPostMapper).isVisibleTo(closed, posterId);

    mockMvc
        .perform(offerRequest(closed, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(NOT_ACCEPTING));
  }

  @Test
  @DisplayName("[SEK-03] 날짜가 모두 지난 OPEN 구직 글에 제안하면 409 INVALID_STATE이고 message가 안내 문구다")
  void expiredSeekerPostIsInvalidState() throws Exception {
    long expired =
        SeekerPostFixture.insert(jdbc, otherId, "OPEN", CREATED_AT, List.of(TODAY.minusDays(1)));

    mockMvc
        .perform(offerRequest(expired, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(NOT_ACCEPTING));
  }

  @Test
  @DisplayName("[SEK-03] HIDDEN 공고로 제안하면 409 INVALID_STATE다")
  void pendingJobIsInvalidState() throws Exception {
    long pending = JobFixture.insert(jdbc, posterId, "HIDDEN");

    mockMvc
        .perform(offerRequest(postId, pending))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
  }

  @Test
  @DisplayName("[SEK-03] 오늘이 첫 작업일인 OPEN 공고로 제안하면 409 INVALID_STATE다")
  void firstWorkDateTodayIsInvalidState() throws Exception {
    long startsToday = JobFixture.insert(jdbc, posterId, "OPEN", CREATED_AT, List.of(TODAY));

    mockMvc
        .perform(offerRequest(postId, startsToday))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
  }

  @Test
  @DisplayName(
      "[SEK-03] 작업일 3일 공고에서 2일을 workDates로 제안하면 201 OFFERED이고 응답 workDates가 그 2일이며 job_offer_date가 2행이다")
  void offersChosenDates() throws Exception {
    long job = threeDayJob();
    List<String> chosen = List.of(TODAY.plusDays(5).toString(), TODAY.plusDays(7).toString());

    mockMvc
        .perform(offerRequest(poster, postId, offerBody(job, chosen, null)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("OFFERED"))
        .andExpect(jsonPath("$.workDates").value(contains(chosen.get(0), chosen.get(1))))
        .andExpect(jsonPath("$.job.workDates.length()").value(3));

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_offer_date d JOIN job_offer o ON o.id = d.offer_id"
                    + " WHERE o.job_post_id = ?",
                Integer.class,
                job))
        .isEqualTo(2);
  }

  @Test
  @DisplayName("[SEK-03] workDates가 없음이면 400 INVALID_INPUT(field workDates)이다")
  void missingWorkDatesIsInvalid() throws Exception {
    mockMvc
        .perform(offerRequest(poster, postId, "{\"jobPostId\":%d}".formatted(jobId)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("필수 항목입니다. 값을 입력하거나 고르세요.")));
    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-03] workDates가 빈 배열이면 400 INVALID_INPUT(field workDates)이다")
  void emptyWorkDatesIsInvalid() throws Exception {
    mockMvc
        .perform(offerRequest(poster, postId, offerBody(jobId, List.of(), null)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("필수 항목입니다. 값을 입력하거나 고르세요.")));
    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-03] workDates에 null 요소가 있으면 400 INVALID_INPUT(field workDates)이다")
  void nullElementIsInvalid() throws Exception {
    mockMvc
        .perform(
            offerRequest(
                poster, postId, "{\"jobPostId\":%d,\"workDates\":[null]}".formatted(jobId)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("필수 항목입니다. 값을 입력하거나 고르세요.")));
    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-03] workDates에 공고의 작업일이 아닌 날짜가 있으면 400 INVALID_INPUT(field workDates)이다")
  void dateOutsideJobIsInvalid() throws Exception {
    mockMvc
        .perform(
            offerRequest(
                poster, postId, offerBody(jobId, List.of(TODAY.plusDays(9).toString()), null)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message")
                .value(contains("공고의 작업일이 아닌 날짜가 있습니다. 날짜를 다시 고르세요.")));
    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-03] workDates에 같은 날짜가 두 번 있으면 400 INVALID_INPUT(field workDates)이다")
  void duplicateDateIsInvalid() throws Exception {
    String day = TODAY.plusDays(5).toString();

    mockMvc
        .perform(offerRequest(poster, postId, offerBody(jobId, List.of(day, day), null)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workDates")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("같은 날짜가 두 번 들어 있습니다. 중복을 지우세요.")));
    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName(
      "[SEK-03] (E-29) 제안할 날짜 중 하나가 가득 차면 409 HEADCOUNT_FULL이고 그 날짜를 뺀 workDates로 보내면 201이다")
  void fullDateIsHeadcountFull() throws Exception {
    long job = threeDayJob();
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        job,
        TODAY.plusDays(5));
    String full = TODAY.plusDays(5).toString();
    String open = TODAY.plusDays(6).toString();

    mockMvc
        .perform(offerRequest(poster, postId, offerBody(job, List.of(full, open), null)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HEADCOUNT_FULL"));
    assertThat(offerCount(job, "OFFERED")).isZero();

    mockMvc
        .perform(offerRequest(poster, postId, offerBody(job, List.of(open), null)))
        .andExpect(status().isCreated());
  }

  private long threeDayJob() {
    return JobFixture.insert(
        jdbc,
        posterId,
        "OPEN",
        CREATED_AT,
        List.of(TODAY.plusDays(5), TODAY.plusDays(6), TODAY.plusDays(7)));
  }

  @Test
  @DisplayName("[SEK-03] 정원이 차서 CLOSED인 공고로 제안하면 409 HEADCOUNT_FULL이다")
  void fullClosedJobIsHeadcountFull() throws Exception {
    jdbc.update("UPDATE job_post SET status = 'CLOSED' WHERE id = ?", jobId);
    JobFixture.fill(jdbc, jobId);

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HEADCOUNT_FULL"));
  }

  @Test
  @DisplayName("[SEK-03] 첫 작업일이 지나 CLOSED인 공고로 제안하면 409 INVALID_STATE다")
  void dateClosedJobIsInvalidState() throws Exception {
    long started =
        JobFixture.insert(jdbc, posterId, "CLOSED", CREATED_AT, List.of(TODAY.minusDays(1)));

    mockMvc
        .perform(offerRequest(postId, started))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
  }

  @Test
  @DisplayName("[SEK-03] 정원이 차지 않았는데 CLOSED이고 첫 작업일 전인 공고로 제안하면 409 INVALID_STATE다")
  void notFullClosedJobBeforeFirstWorkDateIsInvalidState() throws Exception {
    jdbc.update("UPDATE job_post SET status = 'CLOSED' WHERE id = ?", jobId);

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[SEK-03] 같은 공고에 그 구직자의 APPLIED 지원이 있으면 409 DUPLICATE이고 지원자 관리 안내 message다")
  void appliedApplicationIsDuplicate() throws Exception {
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.message").value("이 구직자가 이미 이 공고에 지원했어요. 지원자 관리에서 수락해 주세요."));
  }

  @Test
  @DisplayName("[SEK-03] 같은 공고에 그 구직자의 OFFERED 제안이 있으면 409 DUPLICATE이고 응답 대기 안내 message다")
  void offeredOfferIsDuplicate() throws Exception {
    JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.message").value("이 공고로 보낸 제안이 아직 응답을 기다리고 있어요."));
  }

  @Test
  @DisplayName("[SEK-03] (E-25) 같은 공고에 그 구직자의 REJECTED 지원이 있으면 409 INVALID_STATE다")
  void rejectedApplicationIsInvalidState() throws Exception {
    ApplicationFixture.insert(jdbc, jobId, workerId, "REJECTED");

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value("이 공고로는 이 구직자에게 다시 제안할 수 없어요."));
  }

  @Test
  @DisplayName("[SEK-03] (E-25) 같은 공고에 그 구직자가 거절한 DECLINED 제안이 있으면 409 INVALID_STATE다")
  void declinedOfferIsInvalidState() throws Exception {
    JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "DECLINED");

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value("이 공고로는 이 구직자에게 다시 제안할 수 없어요."));
  }

  @Test
  @DisplayName("[SEK-03] (E-25) 구인자가 철회한 CANCELED(POSTER) 제안만 있으면 다시 제안해 201이다")
  void canceledOfferAllowsNewOffer() throws Exception {
    JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "CANCELED");

    mockMvc.perform(offerRequest(postId, jobId)).andExpect(status().isCreated());

    assertThat(offerCount(jobId, "OFFERED")).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[SEK-03] 공고의 OFFERED 제안이 20건이면 다른 구직자에게 제안해도 409 INVALID_STATE이고 하나를 철회하면 다시 제안할 수 있다")
  void offeredLimitBoundary() throws Exception {
    MemberFixture.insertMany(jdbc, "cap", 20, "ACTIVE");
    List<Long> others =
        jdbc.queryForList("SELECT id FROM member WHERE email LIKE 'cap%' ORDER BY id", Long.class);
    long firstOffer = 0;
    for (long memberId : others) {
      long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, memberId, "OFFERED");
      firstOffer = firstOffer == 0 ? offerId : firstOffer;
    }

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value("응답을 기다리는 제안이 많아 더 보낼 수 없어요. 지난 제안을 정리해 주세요."));

    mockMvc.perform(cancelRequest(poster, firstOffer)).andExpect(status().isOk());
    mockMvc.perform(offerRequest(postId, jobId)).andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[SEK-03] 같은 공고로 한 구직자에게 하루 세 번까지 제안하고 네 번째는 429 DAILY_LIMIT이며 제안과 알림이 늘지 않는다")
  void fourthOfferOfDayIsDailyLimit() throws Exception {
    for (int i = 0; i < 3; i++) {
      mockMvc.perform(offerRequest(postId, jobId)).andExpect(status().isCreated());
      jdbc.update(
          "UPDATE job_offer SET status = 'CANCELED', canceled_by = 'POSTER', canceled_at = offered_at WHERE job_post_id = ?",
          jobId);
    }

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("DAILY_LIMIT"))
        .andExpect(jsonPath("$.message").value("이 공고로는 이 구직자에게 오늘 더 제안할 수 없어요. 내일 다시 제안해 주세요."));

    assertThat(offerCount(jobId, "CANCELED")).isEqualTo(3);
    assertThat(offerCount(jobId, "OFFERED")).isZero();
    assertThat(notificationCount(workerId, "OFFER_RECEIVED")).isEqualTo(3);
  }

  @Test
  @DisplayName("[SEK-03] 어제 보낸 제안과 다른 공고, 다른 구직자의 제안은 하루 제안 횟수에 세지 않는다")
  void dailyLimitCountsOnlySameJobWorkerAndDay() throws Exception {
    LocalDateTime midnight = TODAY.atStartOfDay();
    long otherPost = inProgressPost(otherId);
    canceledAt(jobId, postId, workerId, midnight);
    canceledAt(jobId, postId, workerId, midnight);
    canceledAt(jobId, postId, workerId, midnight.minusSeconds(1));
    canceledAt(openJob(posterId), postId, workerId, midnight);
    canceledAt(jobId, otherPost, otherId, midnight);

    mockMvc.perform(offerRequest(postId, jobId)).andExpect(status().isCreated());
  }

  private void canceledAt(long job, long seekerPost, long workerOf, LocalDateTime at) {
    JobOfferFixture.insert(jdbc, job, seekerPost, posterId, workerOf, "CANCELED", at, null);
  }

  @Test
  @DisplayName("[SEK-03] message가 201자면 400 INVALID_INPUT(field message) 하나다")
  void tooLongMessageIsInvalidInput() throws Exception {
    mockMvc
        .perform(offerRequest(poster, postId, offerBody(jobId, "가".repeat(201))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(1)))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("message")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains("남길 말은 200자 이하로 입력해 주세요.")));
  }

  @Test
  @DisplayName("[SEK-03] 공백만 있는 message는 201이고 message가 null로 저장된다")
  void blankMessageIsStoredAsNull() throws Exception {
    mockMvc
        .perform(offerRequest(poster, postId, offerBody(jobId, "   ")))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.message").value(nullValue()));

    assertThat(
            jdbc.queryForList(
                "SELECT message FROM job_offer WHERE job_post_id = ?", String.class, jobId))
        .containsExactly((String) null);
  }

  @Test
  @DisplayName("[SEK-03] jobPostId가 없으면 400 INVALID_INPUT(field jobPostId) 하나다")
  void missingJobPostIdIsInvalidInput() throws Exception {
    mockMvc
        .perform(offerRequest(poster, postId, "{\"workDates\":[\"2031-01-01\"]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(1)))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("jobPostId")))
        .andExpect(
            jsonPath("$.fieldErrors[*].message").value(contains("필수 항목입니다. 값을 입력하거나 고르세요.")));
  }

  @Test
  @DisplayName("[SEK-03] 관리자가 제안하거나 받은 목록을 조회하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    mockMvc
        .perform(offerRequest(admin, postId, offerBody(jobId)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(get("/api/offers/received").session(admin))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }
}
