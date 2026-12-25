package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.member.service.PasswordAttemptLimiter;
import com.farmlink.member.service.PasswordAttemptLimiter.LockStatus;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.PasswordAttempts;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Duration;
import java.time.Instant;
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
  private static final String UNKNOWN_EMAIL = "loginlock-none@farm.com";
  private static final String IP = "10.1.0.1";
  private static final String OTHER_IP = "10.1.0.2";
  private static final int MAX_FAILURES = PasswordAttempts.MAX_FAILURES;
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordAttemptLimiter attemptLimiter;

  @BeforeEach
  void fixClock() {
    doReturn(NOW).when(clock).instant();
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member WHERE email = ?", EMAIL);
    attemptLimiter.clear(EMAIL, null);
    attemptLimiter.clear(UNKNOWN_EMAIL, null);
  }

  @Test
  @DisplayName("[MEM-09] 한 IP에서 설정값 횟수만큼 연속 실패한 뒤 같은 IP에서 올바른 비밀번호로 로그인하면 423 LOGIN_LOCKED다")
  void lockedAfterConsecutiveFailures() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    failTimes(EMAIL, IP, MAX_FAILURES);

    login(EMAIL, PASSWORD, IP)
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));
  }

  @Test
  @DisplayName("[MEM-09] 다른 IP에서 설정값 횟수만큼 실패해도 본인 IP에서 올바른 비밀번호로 로그인하면 200이다")
  void otherIpFailuresDoNotLock() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    failTimes(EMAIL, OTHER_IP, MAX_FAILURES);
    login(EMAIL, PASSWORD, OTHER_IP).andExpect(status().isLocked());

    login(EMAIL, PASSWORD, IP).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-09] 없는 이메일도 설정값 횟수만큼 실패하면 다음 로그인은 가입한 이메일과 같은 423 LOGIN_LOCKED다")
  void unknownEmailLocksLikeMember() throws Exception {
    failTimes(UNKNOWN_EMAIL, IP, MAX_FAILURES);

    login(UNKNOWN_EMAIL, PASSWORD, IP)
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.code").value("LOGIN_LOCKED"));
  }

  @Test
  @DisplayName("[MEM-09] 잠금 중에 틀린 비밀번호로 로그인하면 423이고 잠금 시간이 지나면 올바른 비밀번호로 로그인할 수 있다")
  void lockedWrongPasswordDoesNotExtend() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    failTimes(EMAIL, IP, MAX_FAILURES);
    doReturn(NOW.plus(Duration.ofMinutes(9))).when(clock).instant();
    login(EMAIL, "wrong1234", IP).andExpect(status().isLocked());

    doReturn(NOW.plus(Duration.ofMinutes(10))).when(clock).instant();

    login(EMAIL, PASSWORD, IP).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-09] 설정값보다 1회 적게 실패한 뒤 로그인에 성공하면 실패 횟수를 0부터 다시 센다")
  void successResetsFailCount() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    failTimes(EMAIL, IP, MAX_FAILURES - 1);
    login(EMAIL, PASSWORD, IP).andExpect(status().isOk());

    failTimes(EMAIL, IP, MAX_FAILURES - 1);

    login(EMAIL, PASSWORD, IP).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[MEM-09] 잠긴 이메일에 DB 비교가 건너뛰는 제어 문자를 끼워 올바른 비밀번호로 로그인해도 200이 아니다")
  void ignorableCharacterDoesNotBypassLock() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    failTimes(EMAIL, IP, MAX_FAILURES);
    String disguised = "login\\u0001lock@farm.com";

    login(disguised, PASSWORD, IP).andExpect(status().isUnauthorized());

    attemptLimiter.clear(disguised.replace("\\u0001", "\u0001"), null);
  }

  @Test
  @DisplayName("[MEM-09] 가입할 수 없는 길이의 이메일로 실패한 로그인은 실패 계수에 남기지 않는다")
  void overlongEmailIsNotCounted() throws Exception {
    String overlong = "a".repeat(200) + "@farm.com";

    login(overlong, "wrong1234", IP).andExpect(status().isUnauthorized());

    assertThat(attemptLimiter.loginStatus(overlong)).isEqualTo(new LockStatus(0, null));
  }

  @Test
  @DisplayName(
      "[MEM-09] 설정값보다 1회 적게 실패한 이메일과 IP로 틀린 비밀번호 로그인 두 건을 동시에 보내면 한 건만 횟수를 채워 잠그고 다른 한 건은 423이다")
  void concurrentFailuresLockOnce() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    failTimes(EMAIL, IP, MAX_FAILURES - 1);

    List<Integer> statuses =
        race(loginRequest(EMAIL, "wrong1234", IP), loginRequest(EMAIL, "wrong1234", IP));

    assertThat(statuses).containsExactlyInAnyOrder(401, 423);
    login(EMAIL, PASSWORD, IP).andExpect(status().isLocked());
  }

  private void failTimes(String email, String ip, int times) throws Exception {
    for (int i = 0; i < times; i++) {
      login(email, "wrong1234", ip).andExpect(status().isUnauthorized());
    }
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

  private ResultActions login(String email, String password, String ip) throws Exception {
    return mockMvc.perform(loginRequest(email, password, ip));
  }

  private static MockHttpServletRequestBuilder loginRequest(
      String email, String password, String ip) {
    return withToken(post("/api/auth/login"))
        .header("X-Forwarded-For", ip)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password));
  }
}
