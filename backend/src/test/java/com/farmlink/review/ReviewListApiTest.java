package com.farmlink.review;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReviewFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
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
class ReviewListApiTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long workerId;
  private long posterId;
  private long adminId;
  private MockHttpSession viewer;

  @BeforeEach
  void setUp() throws Exception {
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    viewer = login("worker@farm.com");
  }

  @Test
  @DisplayName("[REV-01] 평가 3건을 받은 회원의 받은 평가를 조회하면 최신순 3건이다")
  void newestFirst() throws Exception {
    long first = reviewReceived(workerId, 3, LocalDateTime.of(2031, 3, 1, 9, 0));
    long third = reviewReceived(workerId, 5, LocalDateTime.of(2031, 3, 3, 9, 0));
    long second = reviewReceived(workerId, 4, LocalDateTime.of(2031, 3, 2, 9, 0));

    mockMvc
        .perform(get("/api/members/{id}/reviews", workerId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.content.length()").value(3))
        .andExpect(jsonPath("$.content[0].id").value(third))
        .andExpect(jsonPath("$.content[1].id").value(second))
        .andExpect(jsonPath("$.content[2].id").value(first))
        .andExpect(jsonPath("$.content[0].rating").value(5))
        .andExpect(jsonPath("$.content[0].reviewerId").doesNotExist())
        .andExpect(jsonPath("$.content[0].reviewerName").value("김*부"))
        .andExpect(jsonPath("$.content[0].comment").value("좋았습니다."))
        .andExpect(jsonPath("$.content[0].createdAt").value("2031-03-03T09:00:00+09:00"));
  }

  @Test
  @DisplayName("[PRV-02] 받은 평가 목록 본문에 작성자의 가리지 않은 이름, 회원 id, applicationId가 없다")
  void listHidesReviewerNameAndApplicationId() throws Exception {
    reviewReceived(workerId, 5, LocalDateTime.of(2031, 3, 1, 9, 0));

    String body =
        mockMvc
            .perform(get("/api/members/{id}/reviews", workerId).session(viewer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].reviewerName").value("김*부"))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(body)
        .contains("김*부")
        .doesNotContain("김농부")
        .doesNotContain("reviewerId")
        .doesNotContain("applicationId");
  }

  @Test
  @DisplayName("[REV-01] 첫 쪽이 가득 차면 받은 평가 건수는 받은 회원 조건을 적용한 수다")
  void listCountAppliesReviewee() throws Exception {
    reviewReceived(workerId, 4, LocalDateTime.of(2031, 3, 1, 9, 0));
    reviewReceived(workerId, 5, LocalDateTime.of(2031, 3, 2, 9, 0));
    reviewReceived(posterId, 3, LocalDateTime.of(2031, 3, 3, 9, 0));

    mockMvc
        .perform(get("/api/members/{id}/reviews", workerId).param("size", "1").session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[REV-01] 받은 평가는 요청한 회원의 것만 준다")
  void onlyReceivedByTarget() throws Exception {
    reviewReceived(workerId, 3, LocalDateTime.of(2031, 3, 1, 9, 0));
    reviewReceived(posterId, 5, LocalDateTime.of(2031, 3, 2, 9, 0));

    mockMvc
        .perform(get("/api/members/{id}/reviews", workerId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].rating").value(3));
  }

  @Test
  @DisplayName("[REV-01] page와 size로 나누어 조회하면 totalPages를 계산한다")
  void paged() throws Exception {
    for (int day = 1; day <= 3; day++) {
      reviewReceived(workerId, 4, LocalDateTime.of(2031, 3, day, 9, 0));
    }

    mockMvc
        .perform(get("/api/members/{id}/reviews?page=1&size=2", workerId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.page").value(1))
        .andExpect(jsonPath("$.totalPages").value(2));
  }

  @Test
  @DisplayName("[REV-01] 쓴 회원이 탈퇴 상태이면 reviewerName은 탈퇴회원이다")
  void withdrawnReviewerName() throws Exception {
    reviewReceived(workerId, 4, LocalDateTime.of(2031, 3, 1, 9, 0));
    jdbc.update(
        "UPDATE member SET status = 'WITHDRAWN', name = '비식별', email = 'withdrawn-1@farm.com'"
            + " WHERE id = ?",
        posterId);

    mockMvc
        .perform(get("/api/members/{id}/reviews", workerId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].reviewerName").value("탈퇴회원"))
        .andExpect(jsonPath("$.content[0].reviewerId").doesNotExist());
  }

  @Test
  @DisplayName("[REV-01] (D15) ADMIN 회원 id나 없는 id의 받은 평가를 조회하면 404 NOT_FOUND다")
  void adminAndUnknownAreNotFound() throws Exception {
    for (long id : List.of(adminId, 999_999L)) {
      mockMvc
          .perform(get("/api/members/{id}/reviews", id).session(viewer))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
  }

  @Test
  @DisplayName("[REV-01] 받은 평가가 없는 회원은 200이고 빈 목록이다")
  void emptyList() throws Exception {
    mockMvc
        .perform(get("/api/members/{id}/reviews", workerId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.totalPages").value(0))
        .andExpect(jsonPath("$.content").isEmpty());
  }

  private long reviewReceived(long revieweeId, int rating, LocalDateTime createdAt) {
    long reviewerId = revieweeId == workerId ? posterId : workerId;
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 1, 1, 9, 0),
            List.of(LocalDate.of(2031, 2, 1)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
    return ReviewFixture.insert(jdbc, applicationId, reviewerId, revieweeId, rating, createdAt);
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
