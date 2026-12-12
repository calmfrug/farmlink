package com.farmlink.job.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JobSearchPeriodTest {

  @Test
  @DisplayName("검사할 값이 null이면 공고 검색 기간 검사는 통과한다")
  void nullValueIsValid() {
    assertThat(new JobSearchPeriod.Validator().isValid(null, null)).isTrue();
  }
}
