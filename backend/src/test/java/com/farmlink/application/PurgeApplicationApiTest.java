package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.notification.service.PushSubscriptionService;
import com.farmlink.review.service.ReviewService;
import com.farmlink.seeker.service.JobOfferService;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PurgeApplicationApiTest extends IntegrationTestBase {

  private static final LocalDate TARGET_DATE = LocalDate.of(2027, 2, 1);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired MemberService memberService;
  @Autowired JobService jobService;
  @Autowired SeekerPostService seekerPostService;
  @Autowired ReviewService reviewService;
  @Autowired JobOfferService jobOfferService;
  @Autowired NotificationService notificationService;
  @Autowired PushSubscriptionService pushSubscriptionService;

  @Test
  @DisplayName("[PRV-04] 파기 대상 구인자의 공고에 지원한 작업자는 파기 메서드를 모두 부른 뒤에도 내 지원 목록에서 지원과 공고 제목을 그대로 본다")
  void workerStillSeesApplicationAfterPosterPurge() throws Exception {
    long posterId =
        MemberFixture.insert(jdbc, encoder, "purge-api-poster@farm.com", "USER", "WITHDRAWN");
    jdbc.update(
        "UPDATE member SET withdrawn_at = ?, region_code = '46' WHERE id = ?",
        LocalDateTime.of(2027, 1, 2, 10, 0),
        posterId);
    long workerId =
        MemberFixture.insert(jdbc, encoder, "purge-api-worker@farm.com", "USER", "ACTIVE");
    long jobId = JobFixture.insert(jdbc, posterId, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    MockHttpSession worker = login("purge-api-worker@farm.com");

    List<Long> posts = jobService.lockPostsOfPoster(posterId);
    assertThat(posts).containsExactly(jobId);
    assertThat(memberService.lockForPurge(posterId, TARGET_DATE)).isTrue();
    jobService.clearPosts(posts);
    jobService.clearQuestionsOf(posterId);
    seekerPostService.clearIntroOf(posterId);
    reviewService.clearCommentsBy(posterId);
    jobOfferService.clearMessagesOf(posterId);
    notificationService.deleteOf(posterId);
    pushSubscriptionService.deleteOf(posterId);
    memberService.markPurged(posterId);

    mockMvc
        .perform(get("/api/applications/mine").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(applicationId))
        .andExpect(jsonPath("$.content[0].job.title").value("사과 수확 일손"));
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
