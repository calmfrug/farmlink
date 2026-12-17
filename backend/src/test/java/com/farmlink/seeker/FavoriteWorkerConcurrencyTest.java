package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.seeker.service.FavoriteWorkerService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class FavoriteWorkerConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final long GATE_SECONDS = 10;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired FavoriteWorkerService favoriteWorkerService;
  @Autowired PlatformTransactionManager transactionManager;

  @BeforeEach
  void fixClock() {
    doReturn(NOW).when(clock).instant();
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM favorite_worker");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'fwrace-%@farm.com'");
  }

  @RepeatedTest(5)
  @DisplayName("[SEK-06] 같은 작업자를 두 요청이 동시에 담으면 하나는 201이고 하나는 409 DUPLICATE이며 DB 행은 1개다")
  void concurrentAddsLeaveOneRow() throws Exception {
    long posterId = member("fwrace-poster@farm.com", "USER", "ACTIVE");
    long workerId = member("fwrace-worker@farm.com", "USER", "ACTIVE");
    completedApplication(posterId, workerId);
    MockHttpSession first = login("fwrace-poster@farm.com");
    MockHttpSession second = login("fwrace-poster@farm.com");
    CountDownLatch start = new CountDownLatch(1);

    List<String> results;
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> a =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return perform(addRequest(first, workerId));
          });
      Future<String> b =
          executor.submit(() -> {
            start.await(GATE_SECONDS, TimeUnit.SECONDS);
            return perform(addRequest(second, workerId));
          });
      start.countDown();
      results = List.of(a.get(), b.get());
    }

    assertThat(results).containsExactlyInAnyOrder("201", "409 DUPLICATE");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM favorite_worker WHERE poster_id = ? AND worker_id = ?",
                Integer.class,
                posterId,
                workerId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[SEK-06] 작업자 member를 FOR UPDATE로 잡은 동안 담기는 기다리고, 정지로 바뀐 뒤 커밋되면 409 INVALID_STATE이며 favorite_worker 행이 없다")
  void addWaitsForWorkerMemberLockAndSeesSuspension() throws Exception {
    long posterId = member("fwrace-poster@farm.com", "USER", "ACTIVE");
    long workerId = member("fwrace-worker@farm.com", "USER", "ACTIVE");
    completedApplication(posterId, workerId);
    MockHttpSession poster = login("fwrace-poster@farm.com");
    try (Connection lockConnection = DriverManager.getConnection(jdbcUrl(), "root", dbPassword())) {
      lockConnection.setAutoCommit(false);
      try (PreparedStatement lock =
          lockConnection.prepareStatement("SELECT id FROM member WHERE id = ? FOR UPDATE")) {
        lock.setLong(1, workerId);
        try (ResultSet rs = lock.executeQuery()) {
          assertThat(rs.next()).isTrue();
        }
      }
      try (PreparedStatement update =
          lockConnection.prepareStatement("UPDATE member SET status = 'SUSPENDED' WHERE id = ?")) {
        update.setLong(1, workerId);
        assertThat(update.executeUpdate()).isEqualTo(1);
      }
      CountDownLatch start = new CountDownLatch(1);
      try (var executor = Executors.newSingleThreadExecutor()) {
        Future<String> add =
            executor.submit(() -> {
              start.await(GATE_SECONDS, TimeUnit.SECONDS);
              return perform(addRequest(poster, workerId));
            });
        start.countDown();
        awaitLockWait();
        lockConnection.commit();
        assertThat(add.get(GATE_SECONDS * 2, TimeUnit.SECONDS)).isEqualTo("409 INVALID_STATE");
      }
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM favorite_worker WHERE poster_id = ? AND worker_id = ?",
                Integer.class,
                posterId,
                workerId))
        .isZero();
  }

  @Test
  @DisplayName("[SEK-06] 파기가 먼저 잠근 favorite_worker 행을 빼면 기다렸다가 404이고, 파기의 deleteOf는 교착 없이 행을 지운다")
  void removeWaitsForPurgeWithoutDeadlock() throws Exception {
    long posterId = member("fwrace-poster@farm.com", "USER", "ACTIVE");
    long workerId = member("fwrace-worker@farm.com", "USER", "ACTIVE");
    jdbc.update(
        "INSERT INTO favorite_worker (poster_id, worker_id, created_at) VALUES (?, ?, ?)",
        posterId,
        workerId,
        CREATED_AT);
    long id = jdbc.queryForObject("SELECT id FROM favorite_worker", Long.class);
    MockHttpSession poster = login("fwrace-poster@farm.com");

    String removed;
    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<String> remove =
          new TransactionTemplate(transactionManager)
              .execute(tx -> {
                jdbc.queryForObject(
                    "SELECT id FROM favorite_worker WHERE id = ? FOR UPDATE", Long.class, id);
                Future<String> waiting =
                    executor.submit(() -> perform(deleteRequest(poster, workerId)));
                awaitLockWait();
                favoriteWorkerService.deleteOf(workerId);
                return waiting;
              });
      removed = remove.get(GATE_SECONDS * 2, TimeUnit.SECONDS);
    }

    assertThat(removed).isEqualTo("404 NOT_FOUND");
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM favorite_worker", Integer.class)).isZero();
  }

  @Test
  @DisplayName(
      "[SEK-06] 빼기가 먼저 잠근 favorite_worker 행을 deleteOf가 기다렸다가, 빼기가 지우고 커밋하면 둘 다 예외 없이 끝나고 행이 없다")
  void deleteOfWaitsForRemoveWithoutDeadlock() throws Exception {
    long posterId = member("fwrace-poster@farm.com", "USER", "ACTIVE");
    long workerId = member("fwrace-worker@farm.com", "USER", "ACTIVE");
    jdbc.update(
        "INSERT INTO favorite_worker (poster_id, worker_id, created_at) VALUES (?, ?, ?)",
        posterId,
        workerId,
        CREATED_AT);
    long id = jdbc.queryForObject("SELECT id FROM favorite_worker", Long.class);

    try (var executor = Executors.newSingleThreadExecutor()) {
      Future<String> purge =
          new TransactionTemplate(transactionManager)
              .execute(tx -> {
                jdbc.queryForObject(
                    "SELECT id FROM favorite_worker WHERE id = ? FOR UPDATE", Long.class, id);
                Future<String> waiting =
                    executor.submit(() -> {
                      new TransactionTemplate(transactionManager)
                          .executeWithoutResult(inner -> favoriteWorkerService.deleteOf(workerId));
                      return "OK";
                    });
                awaitLockWait();
                favoriteWorkerService.remove(posterId, workerId);
                return waiting;
              });
      assertThat(purge.get(GATE_SECONDS * 2, TimeUnit.SECONDS)).isEqualTo("OK");
    }
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM favorite_worker", Integer.class)).isZero();
  }

  private void awaitLockWait() {
    try (Connection root = DriverManager.getConnection(jdbcUrl(), "root", dbPassword());
        Statement statement = root.createStatement()) {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(GATE_SECONDS);
      while (System.nanoTime() < deadline) {
        try (ResultSet rs =
            statement.executeQuery("SELECT COUNT(*) FROM performance_schema.data_lock_waits")) {
          if (rs.next() && rs.getInt(1) > 0) {
            return;
          }
        }
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
    throw new IllegalStateException("no lock wait was observed");
  }

  private long member(String email, String type, String status) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, type, status);
  }

  private void completedApplication(long posterId, long workerId) {
    long jobId = JobFixture.insert(jdbc, posterId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5)));
    ApplicationFixture.insertFinished(
        jdbc, jobId, workerId, "COMPLETED", LocalDateTime.of(2031, 3, 8, 18, 0));
  }

  private MockHttpServletRequestBuilder addRequest(MockHttpSession session, long workerId) {
    return withToken(post("/api/favorite-workers"))
        .session(session)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"workerId\":%d}".formatted(workerId));
  }

  private MockHttpServletRequestBuilder deleteRequest(MockHttpSession session, long workerId) {
    return withToken(delete("/api/favorite-workers/{workerId}", workerId)).session(session);
  }

  private String perform(MockHttpServletRequestBuilder request) throws Exception {
    var response = mockMvc.perform(request).andReturn().getResponse();
    int status = response.getStatus();
    if (status < 300) {
      return String.valueOf(status);
    }
    String body = response.getContentAsString();
    for (String code : List.of("DUPLICATE", "INVALID_STATE", "NOT_FOUND", "BLOCKED")) {
      if (body.contains("\"" + code + "\"")) {
        return status + " " + code;
      }
    }
    return status + " " + body;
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
