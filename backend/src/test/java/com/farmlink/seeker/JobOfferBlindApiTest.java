package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobOfferFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JobOfferBlindApiTest extends JobOfferApiBase {

  @Test
  @DisplayName("[RPT-08] 가려진 공고로 구인자가 일 제안을 보내면 409 INVALID_STATE이고 제안 행이 없다")
  void offerOnBlindedJobIsInvalidState() throws Exception {
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", CREATED_AT, jobId);

    mockMvc
        .perform(offerRequest(postId, jobId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(offerCount(jobId, "OFFERED")).isZero();
  }

  @Test
  @DisplayName("[RPT-08] 가려진 공고로 이미 받은 OFFERED 제안을 구직자가 수락하면 200이다")
  void receivedOfferCanBeAccepted() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", CREATED_AT, jobId);

    mockMvc
        .perform(acceptRequest(worker, offerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));
  }
}
