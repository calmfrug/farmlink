package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class LoginLockApiTest extends SpyBeansIntegrationTestBase {

  private static final String EMAIL = "loginlock@farm.com";
  private static final int MAX_FAILURES = 5;
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void fixClock() {
    doReturn(NOW).when(clock).instant();
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member WHERE email = ?", EMAIL);
  }

  @Test
  @DisplayName("[MEM-09] 설정값 횟수만큼 연속 실패한 뒤 올바른 비밀번호로 로그인하면 423 LOGIN_LOCKED다")
  void lockedAfterConsecutiveFailures() throws Exception {
    long id = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    for (int i = 0; i < MAX_FAILURES; i++) {
      login("wrong1234").andExpect(status().isUnauthorized());
    }

    login(PASSWORD)
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));

    assertThat(lockedUntil(id)).isEqualTo(NOW_KST.plusMinutes(10));
  }

  @Test
  @DisplayName("[MEM-09] 잠금 중에 틀린 비밀번호로 로그인하면 423이고 login_fail_count와 login_locked_until이 바뀌지 않는다")
  void lockedWrongPasswordChangesNothing() throws Exception {
    long id = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    LocalDateTime lockedUntil = NOW_KST.plusMinutes(5);
    jdbc.update(
        "UPDATE member SET login_fail_count = 2, login_locked_until = ? WHERE id = ?",
        Timestamp.valueOf(lockedUntil),
        id);

    login("wrong1234")
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));

    assertThat(failCount(id)).isEqualTo(2);
    assertThat(lockedUntil(id)).isEqualTo(lockedUntil);
  }

  @Test
  @DisplayName("[MEM-09] 설정값보다 1회 적게 실패한 뒤 로그인에 성공하면 login_fail_count가 0이다")
  void successResetsFailCount() throws Exception {
    long id = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    for (int i = 0; i < MAX_FAILURES - 1; i++) {
      login("wrong1234").andExpect(status().isUnauthorized());
    }
    assertThat(failCount(id)).isEqualTo(MAX_FAILURES - 1);

    login(PASSWORD).andExpect(status().isOk());

    assertThat(failCount(id)).isZero();
  }

  @Test
  @DisplayName(
      "[MEM-09] 설정값보다 1회 적게 실패한 회원에게 틀린 비밀번호 로그인 두 건을 동시에 보내면 한 건만 횟수를 채워 잠그고 다른 한 건은 423이다")
  void concurrentFailuresLockOnce() throws Exception {
    long id = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    jdbc.update("UPDATE member SET login_fail_count = ? WHERE id = ?", MAX_FAILURES - 1, id);

    List<Integer> statuses = race(loginRequest("wrong1234"), loginRequest("wrong1234"));

    assertThat(statuses).containsExactlyInAnyOrder(401, 423);
    assertThat(failCount(id)).isZero();
    assertThat(lockedUntil(id)).isEqualTo(NOW_KST.plusMinutes(10));
  }

  private List<Integer> race(MockHttpServletRequestBuilder... requests) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<Future<Integer>> futures = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(requests.length)) {
      for (MockHttpServletRequestBuilder request : requests) {
        futures.add(
            executor.submit(() -> {
              start.await();
              return mockMvc.perform(request).andReturn().getResponse().getStatus();
            }));
      }
      start.countDown();
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> future : futures) {
        statuses.add(future.get());
      }
      return statuses;
    }
  }

  private ResultActions login(String password) throws Exception {
    return mockMvc.perform(loginRequest(password));
  }

  private static MockHttpServletRequestBuilder loginRequest(String password) {
    return withToken(post("/api/auth/login"))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, password));
  }

  private int failCount(long id) {
    return jdbc.queryForObject(
        "SELECT login_fail_count FROM member WHERE id = ?", Integer.class, id);
  }

  private LocalDateTime lockedUntil(long id) {
    return jdbc.queryForObject(
        "SELECT login_locked_until FROM member WHERE id = ?", LocalDateTime.class, id);
  }
}
