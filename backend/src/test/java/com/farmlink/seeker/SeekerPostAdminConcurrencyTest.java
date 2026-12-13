package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class SeekerPostAdminConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final String AUTHOR = "hide-author@farm.com";
  private static final String ADMIN = "hide-admin@farm.com";
  private static final String NEW_TITLE = "평일 오전 선별 작업 가능해요";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM seeker_post_date");
    jdbc.update("DELETE FROM seeker_post");
    jdbc.update("DELETE FROM member WHERE email IN (?, ?)", AUTHOR, ADMIN);
  }

  @RepeatedTest(10)
  @DisplayName(
      "[SEK-05] OPEN 글에 관리자의 내리기와 작성자의 수정을 동시에 보내면 교착이 없고 내리기는 200이며 내리기가 먼저면 수정은 409 INVALID_STATE다")
  void hideVersusUpdate() throws Exception {
    long authorId = MemberFixture.insert(jdbc, passwordEncoder, AUTHOR, "USER", "ACTIVE");
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN, "ADMIN", "ACTIVE");
    long postId =
        SeekerPostFixture.insert(
            jdbc,
            authorId,
            "OPEN",
            LocalDateTime.now(clock),
            List.of(LocalDate.now(clock).plusDays(2)));
    MockHttpSession author = login(AUTHOR);
    MockHttpSession admin = login(ADMIN);
    CountDownLatch start = new CountDownLatch(1);

    int hide;
    int update;
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<Integer> hiding =
          executor.submit(() -> {
            start.await();
            return statusOf(
                withToken(post("/api/admin/seeker-posts/{id}/hide", postId))
                    .session(admin)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"부적절한 소개 문구가 있어요.\"}"));
          });
      Future<Integer> updating =
          executor.submit(() -> {
            start.await();
            return statusOf(
                withToken(patch("/api/seeker-posts/{id}", postId))
                    .session(author)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"%s\"}".formatted(NEW_TITLE)));
          });
      start.countDown();
      hide = hiding.get();
      update = updating.get();
    }

    assertThat(hide).isEqualTo(200);
    assertThat(update).isIn(200, 409);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM seeker_post WHERE id = ?", String.class, postId))
        .isEqualTo("HIDDEN");
    assertThat(
            jdbc.queryForObject("SELECT title FROM seeker_post WHERE id = ?", String.class, postId))
        .isEqualTo(update == 200 ? NEW_TITLE : "주말 사과 수확 가능해요");
  }

  @Test
  @DisplayName("[SEK-05] 내리기를 먼저 끝낸 뒤 작성자가 수정하면 409 INVALID_STATE이고 제목은 그대로 HIDDEN이다")
  void updateAfterHideIsInvalidState() throws Exception {
    long authorId = MemberFixture.insert(jdbc, passwordEncoder, AUTHOR, "USER", "ACTIVE");
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN, "ADMIN", "ACTIVE");
    long postId =
        SeekerPostFixture.insert(
            jdbc,
            authorId,
            "OPEN",
            LocalDateTime.now(clock),
            List.of(LocalDate.now(clock).plusDays(2)));
    MockHttpSession author = login(AUTHOR);
    MockHttpSession admin = login(ADMIN);

    mockMvc
        .perform(
            withToken(post("/api/admin/seeker-posts/{id}/hide", postId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"부적절한 소개 문구가 있어요.\"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            withToken(patch("/api/seeker-posts/{id}", postId))
                .session(author)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"%s\"}".formatted(NEW_TITLE)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM seeker_post WHERE id = ?", String.class, postId))
        .isEqualTo("HIDDEN");
    assertThat(
            jdbc.queryForObject("SELECT title FROM seeker_post WHERE id = ?", String.class, postId))
        .isEqualTo("주말 사과 수확 가능해요");
  }

  private int statusOf(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc.perform(request).andReturn().getResponse().getStatus();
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
