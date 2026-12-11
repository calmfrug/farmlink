package com.farmlink.admin.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StatsPeriodUnitTest {

  @Test
  @DisplayName("검사할 StatsRequest가 null이면 StatsPeriod 검사는 통과한다")
  void nullRequestIsValid() {
    assertThat(new StatsPeriod.Validator().isValid(null, null)).isTrue();
  }
}
