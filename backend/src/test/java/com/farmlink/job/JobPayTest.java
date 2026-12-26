package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.job.domain.JobPay;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JobPayTest {

  @Test
  @DisplayName("[JOB-01] 시급 10,010원으로 하루 50분이면 하루 급여는 원 미만을 올린 8,342원이다")
  void roundsUpBelowOneWon() {
    assertThat(JobPay.dailyWage(10_010, 50)).isEqualTo(8_342);
  }
}
