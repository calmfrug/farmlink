package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
abstract class JobOfferApiBase extends SpyBeansIntegrationTestBase {

  static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  long posterId;
  long workerId;
  long otherId;
  long adminId;
  MockHttpSession poster;
  MockHttpSession worker;
  MockHttpSession other;
  MockHttpSession admin;
  long jobId;
  long postId;

  @BeforeEach
  void setUpOfferFixtures() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, passwordEncoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, passwordEncoder, "worker@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
    worker = login("worker@farm.com");
    other = login("other@farm.com");
    admin = login("admin@farm.com");
    jobId = openJob(posterId);
    postId = inProgressPost(workerId);
  }

  long openJob(long ownerId) {
    return JobFixture.insert(jdbc, ownerId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5)));
  }

  long inProgressPost(long memberId) {
    return SeekerPostFixture.insert(
        jdbc, memberId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(2), TODAY.plusDays(3)));
  }

  MockHttpServletRequestBuilder offerRequest(
      MockHttpSession session, long seekerPostId, String body) {
    return withToken(post("/api/seeker-posts/{id}/offers", seekerPostId))
        .session(session)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  MockHttpServletRequestBuilder offerRequest(long seekerPostId, long jobPostId) {
    return offerRequest(poster, seekerPostId, offerBody(jobPostId));
  }

  String offerBody(long jobPostId) {
    return offerBody(jobPostId, null);
  }

  String offerBody(long jobPostId, String message) {
    List<String> dates =
        jdbc.queryForList(
            "SELECT work_date FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
            String.class,
            jobPostId);
    return offerBody(jobPostId, dates, message);
  }

  static String offerBody(long jobPostId, List<String> workDates, String message) {
    String dates = String.join(",", workDates.stream().map(d -> "\"" + d + "\"").toList());
    String tail = message == null ? "" : ",\"message\":\"%s\"".formatted(message);
    return "{\"jobPostId\":%d,\"workDates\":[%s]%s}".formatted(jobPostId, dates, tail);
  }

  MockHttpServletRequestBuilder cancelRequest(MockHttpSession session, long offerId) {
    return withToken(post("/api/offers/{id}/cancel", offerId)).session(session);
  }

  MockHttpServletRequestBuilder acceptRequest(MockHttpSession session, long offerId) {
    return withToken(post("/api/offers/{id}/accept", offerId)).session(session);
  }

  MockHttpServletRequestBuilder declineRequest(MockHttpSession session, long offerId) {
    return withToken(post("/api/offers/{id}/decline", offerId)).session(session);
  }

  int offerCount(long jobPostId, String status) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM job_offer WHERE job_post_id = ? AND status = ?",
        Integer.class,
        jobPostId,
        status);
  }

  int notificationCount(long memberId, String type) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE member_id = ? AND type = ?",
        Integer.class,
        memberId,
        type);
  }

  MockHttpSession login(String email) throws Exception {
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
