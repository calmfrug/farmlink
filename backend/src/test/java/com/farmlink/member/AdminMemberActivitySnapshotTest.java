package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class AdminMemberActivitySnapshotTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime DONE_AT = LocalDateTime.of(2031, 3, 30, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired SqlSessionTemplate sqlSession;

  private long workerId;
  private long posterId;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    workerId = MemberFixture.insert(jdbc, encoder, "snap-worker@farm.com", "USER", "ACTIVE");
    posterId = MemberFixture.insert(jdbc, encoder, "snap-poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "snap-admin@farm.com", "ADMIN", "ACTIVE");
    admin = login();
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'snap-%@farm.com'");
  }

  @Test
  @DisplayName("[GRD-07] 활동 집계 도중 지원이 ACCEPTED에서 COMPLETED로 커밋돼도 한 응답은 한 시점의 값이다")
  void acceptedAndCompletedAreNotCountedTwice() throws Exception {
    long jobId = JobFixture.insert(jdbc, posterId, "OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "ACCEPTED");
    afterFirstAggregate(() ->
        jdbc.update(
            "UPDATE job_application SET status = 'COMPLETED', finished_at = ? WHERE id = ?",
            DONE_AT,
            applicationId));

    String body = detail(workerId);

    int accepted = JsonPath.read(body, "$.activity.acceptedWorkCount");
    int completed = JsonPath.read(body, "$.activity.completedAsWorker");
    assertThat(accepted + completed).isEqualTo(1);
  }

  @Test
  @DisplayName("[GRD-07] 활동 집계 도중 공고가 OPEN에서 COMPLETED로 커밋돼도 한 응답은 한 시점의 값이다")
  void openAndCompletedPostsAreNotCountedTwice() throws Exception {
    long jobId = JobFixture.insert(jdbc, posterId, "OPEN");
    ApplicationFixture.insertFinished(jdbc, jobId, workerId, "COMPLETED", DONE_AT);
    afterFirstAggregate(() ->
        jdbc.update(
            "UPDATE job_post SET status = 'COMPLETED', completed_at = ? WHERE id = ?",
            DONE_AT,
            jobId));

    String body = detail(posterId);

    int open = JsonPath.read(body, "$.activity.openPostCount");
    int completed = JsonPath.read(body, "$.activity.completedAsPoster");
    assertThat(open + completed).isEqualTo(1);
  }

  private void afterFirstAggregate(Runnable commitOtherTransaction) {
    doAnswer(
            invocation -> {
              Object activity =
                  sqlSession
                      .getMapper(MemberMapper.class)
                      .findActivity(invocation.getArgument(0), invocation.getArgument(1));
              CompletableFuture.runAsync(commitOtherTransaction).get(10, TimeUnit.SECONDS);
              return activity;
            })
        .when(memberMapper)
        .findActivity(any(), any());
  }

  private String detail(long memberId) throws Exception {
    return mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", memberId)).session(admin))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"snap-admin@farm.com\",\"password\":\"%s\"}"
                            .formatted(PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
