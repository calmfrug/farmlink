package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.mockito.Mockito.inOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.seeker.service.JobOfferService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.MediaType;
import org.springframework.test.util.AopTestUtils;

class JobOfferSystemCancelOrderTest extends JobOfferApiBase {

  @Test
  @DisplayName("[SEK-03] 정지 이벤트에서 application의 APPLIED 취소가 seeker의 제안 취소보다 먼저 실행된다")
  void applicationListenerRunsBeforeSeekerListener() throws Exception {
    ApplicationService applications = AopTestUtils.getUltimateTargetObject(applicationService);
    JobOfferService offers = AopTestUtils.getUltimateTargetObject(jobOfferService);

    mockMvc
        .perform(
            withToken(post("/api/admin/members/{id}/suspend", workerId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}"))
        .andExpect(status().isOk());

    InOrder order = inOrder(applications, offers);
    order.verify(applications).cancelAppliedByMember(workerId);
    order.verify(offers).cancelOfferedByMember(workerId);
  }

  @Test
  @DisplayName("[SEK-03] 탈퇴 이벤트에서 구직 글 잠금(seeker_post)이 제안 취소(job_offer)보다 먼저 실행된다")
  void withdrawLocksSeekerPostBeforeOffers() throws Exception {
    JobOfferService offers = AopTestUtils.getUltimateTargetObject(jobOfferService);

    mockMvc
        .perform(
            withToken(delete("/api/members/me"))
                .session(worker)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"%s\"}".formatted(PASSWORD)))
        .andExpect(status().isNoContent());

    InOrder order = inOrder(seekerPostMapper, offers);
    order.verify(seekerPostMapper).findOpenByMemberForUpdate(workerId);
    order.verify(offers).cancelOfferedOfWorker(workerId);
  }
}
