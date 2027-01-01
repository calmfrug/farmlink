package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.member.PasswordHashProperties.Seats;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PasswordHashSettingsTest {

  private static final Duration AVERAGE_HASH_ON_PROD_SPEC = Duration.ofMillis(230);
  private static final int ESTIMATED_PEAK_THREADS_OF_OTHER_REQUESTS_ON_PROD_SPEC = 33 - 22;

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withUserConfiguration(Settings.class);

  @Test
  @DisplayName("[MEM-02] 대기 한도는 모든 종류의 자리를 다 채웠을 때 운영 사양의 평균 계산 속도로 마지막 차례가 오는 시간보다 길다")
  void maxWaitCoversFullQueueAtAverageSpeed() {
    runner.run(context -> {
      PasswordHashProperties settings = context.getBean(PasswordHashProperties.class);
      int waiting = total(settings.seats()) - settings.maxConcurrent();
      int turnsAhead = Math.ceilDiv(waiting, settings.maxConcurrent());

      assertThat(settings.maxWait())
          .isGreaterThan(AVERAGE_HASH_ON_PROD_SPEC.multipliedBy(turnsAhead));
    });
  }

  @Test
  @DisplayName("[MEM-02] 모든 종류의 자리가 해시에 묶여도 요청 스레드는 운영 사양에서 다른 요청이 쓴 것으로 추정한 최대의 두 배 이상 남는다")
  void seatsLeaveRequestThreadsForOtherRequests() {
    runner.run(context -> {
      PasswordHashProperties settings = context.getBean(PasswordHashProperties.class);
      int requestThreads =
          context.getEnvironment().getRequiredProperty("server.tomcat.threads.max", Integer.class);

      assertThat(requestThreads - total(settings.seats()))
          .isGreaterThanOrEqualTo(2 * ESTIMATED_PEAK_THREADS_OF_OTHER_REQUESTS_ON_PROD_SPEC);
    });
  }

  @Test
  @DisplayName("[MEM-02] 자리는 로그인 22개(동시 계산 2개에 대기 20개), 가입 2개, 로그인한 회원·관리자 작업 2개다")
  void defaultSeats() {
    runner.run(context -> {
      PasswordHashProperties settings = context.getBean(PasswordHashProperties.class);

      assertThat(settings.maxConcurrent()).isEqualTo(2);
      assertThat(settings.seats()).isEqualTo(new Seats(22, 2, 2));
    });
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "seats.login=0",
        "seats.signup=0",
        "seats.signed-in=0",
        "seats.signup=-1",
        "max-concurrent=0",
        "max-wait=-1s"
      })
  @DisplayName("[MEM-02] 자리 수나 동시 계산 수가 1보다 작거나 대기 한도가 음수면 기동이 실패한다")
  void invalidValueFailsStartup(String property) {
    runner
        .withPropertyValues("farmlink.password-hash." + property)
        .run(context ->
            assertThat(context).getFailure().rootCause().hasMessageContaining("seats의 login"));
  }

  @Test
  @DisplayName("[MEM-02] 종류별 자리 설정이 없으면 기동이 실패한다")
  void missingSeatsFailsStartup() {
    new ApplicationContextRunner()
        .withUserConfiguration(Settings.class)
        .withPropertyValues(
            "farmlink.password-hash.max-concurrent=2", "farmlink.password-hash.max-wait=3s")
        .run(context ->
            assertThat(context).getFailure().rootCause().hasMessageContaining("seats의 login"));
  }

  private static int total(Seats seats) {
    return seats.login() + seats.signup() + seats.signedIn();
  }

  @EnableConfigurationProperties(PasswordHashProperties.class)
  static class Settings {}
}
