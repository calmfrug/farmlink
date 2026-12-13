package com.farmlink.seeker;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JobOfferListApiTest extends JobOfferApiBase {

  private static final LocalDateTime T1 = LocalDateTime.of(2031, 3, 5, 9, 0);
  private static final LocalDateTime T2 = LocalDateTime.of(2031, 3, 6, 9, 0);
  private static final LocalDateTime T3 = LocalDateTime.of(2031, 3, 7, 9, 0);

  @Test
  @DisplayName(
      "[SEK-03] 구인자가 공고별 목록을 조회하면 그 공고의 제안만 최신순으로 오고 worker가 채워지고 poster는 null이며 status로 거른다")
  void listByJobReturnsOwnJobOffersNewestFirst() throws Exception {
    long otherPost = inProgressPost(otherId);
    long declined = offer(jobId, postId, workerId, "DECLINED", T1);
    long canceled = offer(jobId, otherPost, otherId, "CANCELED", T2);
    long offered = offer(jobId, postId, workerId, "OFFERED", T3);
    offer(openJob(posterId), postId, workerId, "OFFERED", T3);

    mockMvc
        .perform(get("/api/jobs/{id}/offers", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(contains((int) offered, (int) canceled, (int) declined)))
        .andExpect(jsonPath("$.content[0].worker.id").value(workerId))
        .andExpect(jsonPath("$.content[0].worker.name").isNotEmpty())
        .andExpect(jsonPath("$.content[0].poster").value(nullValue()))
        .andExpect(jsonPath("$.content[0].job.id").value(jobId))
        .andExpect(jsonPath("$.content[0].job.workDates[0]").value("2031-03-15"));
    mockMvc
        .perform(get("/api/jobs/{id}/offers", jobId).param("status", "CANCELED").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) canceled)));
  }

  @Test
  @DisplayName("[SEK-03] 구직자가 받은 목록을 조회하면 자기 제안만 최신순으로 오고 poster가 채워지고 worker는 null이며 status로 거른다")
  void listReceivedReturnsOwnOffersNewestFirst() throws Exception {
    long otherJob = JobFixture.insert(jdbc, posterId, "OPEN");
    long olderOffer = offer(jobId, postId, workerId, "DECLINED", T1);
    long newerOffer = offer(otherJob, postId, workerId, "OFFERED", T3);
    offer(jobId, inProgressPost(otherId), otherId, "OFFERED", T2);

    mockMvc
        .perform(get("/api/offers/received").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) newerOffer, (int) olderOffer)))
        .andExpect(jsonPath("$.content[0].poster.id").value(posterId))
        .andExpect(jsonPath("$.content[0].poster.name").isNotEmpty())
        .andExpect(jsonPath("$.content[0].worker").value(nullValue()))
        .andExpect(jsonPath("$.content[0].job.id").value(otherJob));
    mockMvc
        .perform(get("/api/offers/received").param("status", "DECLINED").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) olderOffer)));
  }

  @Test
  @DisplayName("[SEK-03] 조회할 수 있는 다른 회원의 공고별 목록은 403 FORBIDDEN이다")
  void listByJobOfViewableOthersJobIsForbidden() throws Exception {
    mockMvc
        .perform(get("/api/jobs/{id}/offers", jobId).session(other))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[SEK-03] 조회할 수 없는 다른 회원의 공고나 없는 공고의 목록은 404 NOT_FOUND다")
  void listByJobOfHiddenOrMissingJobIsNotFound() throws Exception {
    long pending = JobFixture.insert(jdbc, posterId, "PENDING");

    mockMvc
        .perform(get("/api/jobs/{id}/offers", pending).session(other))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(get("/api/jobs/{id}/offers", 987654321L).session(poster))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  private long offer(long job, long seekerPost, long workerOf, String status, LocalDateTime at) {
    return JobOfferFixture.insert(jdbc, job, seekerPost, posterId, workerOf, status, at, null);
  }
}
