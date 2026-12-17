package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
abstract class FavoriteWorkerApiBase extends SpyBeansIntegrationTestBase {

  static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  static final LocalDateTime FINISHED_AT = LocalDateTime.of(2031, 3, 8, 18, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionTemplate sqlSession;

  long posterId;
  long workerId;
  long otherId;
  long adminId;
  MockHttpSession poster;
  MockHttpSession worker;
  MockHttpSession other;
  MockHttpSession admin;

  @BeforeEach
  void setUpFavoriteWorkerFixtures() throws Exception {
    doReturn(NOW).when(clock).instant();
    posterId = member("fw-poster@farm.com", "USER", "ACTIVE");
    workerId = member("fw-worker@farm.com", "USER", "ACTIVE");
    otherId = member("fw-other@farm.com", "USER", "ACTIVE");
    adminId = member("fw-admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("fw-poster@farm.com");
    worker = login("fw-worker@farm.com");
    other = login("fw-other@farm.com");
    admin = login("fw-admin@farm.com");
  }

  long member(String email, String type, String status) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, type, status);
  }

  long completedApplication(long poster, long worker, LocalDateTime finishedAt) {
    long jobId = JobFixture.insert(jdbc, poster, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5)));
    return ApplicationFixture.insertFinished(jdbc, jobId, worker, "COMPLETED", finishedAt);
  }

  void favorite(long poster, long worker, LocalDateTime createdAt) {
    jdbc.update(
        "INSERT INTO favorite_worker (poster_id, worker_id, created_at) VALUES (?, ?, ?)",
        poster,
        worker,
        createdAt);
  }

  int favoriteCount(long poster, long worker) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM favorite_worker WHERE poster_id = ? AND worker_id = ?",
        Integer.class,
        poster,
        worker);
  }

  int favoriteCount(long poster) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM favorite_worker WHERE poster_id = ?", Integer.class, poster);
  }

  String addBody(long workerId) {
    return "{\"workerId\":%d}".formatted(workerId);
  }

  MockHttpServletRequestBuilder addRequest(MockHttpSession session, String body) {
    return withToken(post("/api/favorite-workers"))
        .session(session)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  MockHttpServletRequestBuilder addRequest(long workerId) {
    return addRequest(poster, addBody(workerId));
  }

  MockHttpServletRequestBuilder listRequest(MockHttpSession session) {
    return get("/api/favorite-workers").session(session);
  }

  MockHttpServletRequestBuilder stateRequest(MockHttpSession session, long workerId) {
    return get("/api/favorite-workers/{workerId}/state", workerId).session(session);
  }

  MockHttpServletRequestBuilder deleteRequest(MockHttpSession session, long workerId) {
    return withToken(delete("/api/favorite-workers/{workerId}", workerId)).session(session);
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
