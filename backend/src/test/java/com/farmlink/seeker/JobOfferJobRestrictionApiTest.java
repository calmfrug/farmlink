package com.farmlink.seeker;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobOfferFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class JobOfferJobRestrictionApiTest extends JobOfferApiBase {

  private long offerId;

  @BeforeEach
  void insertOffer() {
    offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
  }

  @Test
  @DisplayName("[SEK-03] (E-04) OFFERED 제안만 있는 OPEN 공고의 일당 수정은 409 INVALID_STATE이고 제안 문구를 돌려준다")
  void restrictedFieldIsRejectedWithOfferMessage() throws Exception {
    update("{\"dailyWage\":130000}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value("응답을 기다리는 제안이 있어서 설명과 사진만 고칠 수 있어요."));

    assertThat(
            jdbc.queryForObject(
                "SELECT daily_wage FROM job_post WHERE id = ?", Integer.class, jobId))
        .isEqualTo(120000);
  }

  @Test
  @DisplayName("[SEK-03] (E-04) OFFERED 제안만 있는 OPEN 공고의 설명 수정은 200이고 OPEN을 유지한다")
  void descriptionEditKeepsOpen() throws Exception {
    update("{\"description\":\"점심을 드려요.\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"))
        .andExpect(jsonPath("$.description").value("점심을 드려요."));
  }

  @Test
  @DisplayName("[SEK-03] (E-13) OFFERED 제안이 있는 OPEN 공고의 삭제는 409 INVALID_STATE이고 제안 문구를 돌려준다")
  void deleteIsRejectedWithOfferMessage() throws Exception {
    remove()
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value("응답을 기다리는 제안이 있어서 삭제할 수 없어요. 제안을 철회해 주세요."));

    assertThat(offerCount(jobId, "OFFERED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-03] (E-13) 제안을 철회하면 공고 삭제가 204이고 그 제안 행도 지워진다")
  void deleteAfterCancelRemovesOfferRows() throws Exception {
    mockMvc.perform(cancelRequest(poster, offerId)).andExpect(status().isOk());

    remove().andExpect(status().isNoContent());

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_offer WHERE job_post_id = ?", Integer.class, jobId))
        .isZero();
  }

  @Test
  @DisplayName(
      "[SEK-03] OFFERED 제안만 있는 공고는 상세의 hasActiveApplications가 true이고 내 공고 목록의 editable이 true, deletable이 false다")
  void offeredOfferCountsAsActivity() throws Exception {
    mockMvc
        .perform(get("/api/jobs/{id}", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasActiveApplications").value(true));
    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(jobId))
        .andExpect(jsonPath("$.content[0].editable").value(true))
        .andExpect(jsonPath("$.content[0].deletable").value(false));
  }

  private ResultActions update(String body) throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/jobs/{id}", jobId))
            .session(poster)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions remove() throws Exception {
    return mockMvc.perform(withToken(delete("/api/jobs/{id}", jobId)).session(poster));
  }
}
