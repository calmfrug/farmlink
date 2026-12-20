package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

class ApplicationApplyLockWaitApiTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'arl-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[BAT-01] 다른 연결이 공고 행을 FOR UPDATE로 쥔 채 지원 요청을 보내면 MySQL 기본 잠금 대기 50초를 다 기다리지 않고 10초 안에 409 CONFLICT_RETRY이고 지원 행이 생기지 않는다")
  void applyReturnsConflictRetryWhenJobLocked() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "arl-poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "arl-worker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 4, 1)));
    MockHttpSession worker = login("arl-worker@farm.com");
    Connection holder = openLockHolder();
    try {
      lockJob(holder, jobId);
      long begin = System.nanoTime();

      mockMvc
          .perform(
              withToken(post("/api/jobs/{id}/applications", jobId))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(ApplicationFixture.applyBody(jdbc, jobId))
                  .session(worker))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("CONFLICT_RETRY"));
      DeadlockWatch.clear();

      assertThat(Duration.ofNanos(System.nanoTime() - begin)).isLessThan(Duration.ofSeconds(10));
    } finally {
      rollbackAndClose(holder);
    }

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", Integer.class, jobId))
        .isZero();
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

  private Connection openLockHolder() throws SQLException {
    Connection connection = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword());
    connection.setAutoCommit(false);
    return connection;
  }

  private void lockJob(Connection connection, long jobId) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT id FROM job_post WHERE id = ? FOR UPDATE")) {
      statement.setLong(1, jobId);
      try (ResultSet result = statement.executeQuery()) {
        assertThat(result.next()).isTrue();
      }
    }
  }

  private void rollbackAndClose(Connection connection) {
    try {
      connection.rollback();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    } finally {
      try {
        connection.close();
      } catch (SQLException e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
