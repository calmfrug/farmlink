package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobOfferFixture;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JobOfferCancelApiTest extends JobOfferApiBase {

  @Test
  @DisplayName(
      "[SEK-03] 구인자가 OFFERED 제안을 철회하면 200 CANCELED, canceledBy POSTER이고 구직자에게 OFFER_CANCELED 알림이 생긴다")
  void cancelMarksCanceledAndNotifies() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");

    mockMvc
        .perform(cancelRequest(poster, offerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(offerId))
        .andExpect(jsonPath("$.status").value("CANCELED"))
        .andExpect(jsonPath("$.canceledBy").value("POSTER"))
        .andExpect(jsonPath("$.canceledAt").isNotEmpty())
        .andExpect(jsonPath("$.worker.id").value(workerId));

    assertThat(offerCount(jobId, "CANCELED")).isEqualTo(1);
    assertThat(notificationCount(workerId, "OFFER_CANCELED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-03] 이미 철회한 제안을 다시 철회하면 409 INVALID_STATE다")
  void cancelTwiceIsInvalidState() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    mockMvc.perform(cancelRequest(poster, offerId)).andExpect(status().isOk());

    mockMvc
        .perform(cancelRequest(poster, offerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(notificationCount(workerId, "OFFER_CANCELED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-03] 구직자나 제3자가 철회하면 403 FORBIDDEN이고 제안은 OFFERED로 남는다")
  void nonPosterIsForbidden() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");

    mockMvc
        .perform(cancelRequest(worker, offerId))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(cancelRequest(other, offerId))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(offerCount(jobId, "OFFERED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-03] 없는 제안을 철회하면 404 NOT_FOUND다")
  void missingOfferIsNotFound() throws Exception {
    mockMvc
        .perform(cancelRequest(poster, 987654321L))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[NOT-02] 제안과 철회의 알림 문구는 공고 제목을 넣은 SCREENS 문구이고 applicationId는 null이다")
  void notificationMessagesUseScreenText() throws Exception {
    mockMvc.perform(offerRequest(postId, jobId)).andExpect(status().isCreated());
    long offerId =
        jdbc.queryForObject("SELECT id FROM job_offer WHERE job_post_id = ?", Long.class, jobId);
    mockMvc.perform(cancelRequest(poster, offerId)).andExpect(status().isOk());

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT type, message, application_id, job_post_id FROM notification"
                + " WHERE member_id = ? ORDER BY id",
            workerId);
    assertThat(rows)
        .extracting(row -> row.get("type"), row -> row.get("message"))
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple("OFFER_RECEIVED", "\"사과 수확 일손\" 공고로 일 제안이 왔어요."),
            org.assertj.core.groups.Tuple.tuple(
                "OFFER_CANCELED", "\"사과 수확 일손\" 공고의 일 제안을 구인자가 철회했어요."));
    assertThat(rows)
        .allSatisfy(row -> {
          assertThat(row.get("application_id")).isNull();
          assertThat(row.get("job_post_id")).isEqualTo(jobId);
        });
  }
}
