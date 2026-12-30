package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PasswordHashSettingsTest {

  private static final Duration AVERAGE_HASH_ON_PROD_SPEC = Duration.ofMillis(230);

  @Test
  @DisplayName("[MEM-02] 대기 한도는 자리를 다 채웠을 때 운영 사양의 평균 계산 속도로 마지막 차례가 오는 시간보다 길다")
  void maxWaitCoversFullQueueAtAverageSpeed() {
    new ApplicationContextRunner()
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withUserConfiguration(Settings.class)
        .run(context -> {
          PasswordHashProperties settings = context.getBean(PasswordHashProperties.class);
          int turnsAhead = Math.ceilDiv(settings.maxWaiting(), settings.maxConcurrent());

          assertThat(settings.maxWait())
              .isGreaterThan(AVERAGE_HASH_ON_PROD_SPEC.multipliedBy(turnsAhead));
        });
  }

  @EnableConfigurationProperties(PasswordHashProperties.class)
  static class Settings {}
}
