package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.job.domain.JobPay;
import java.time.LocalTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JobPayTest {

  @Test
  @DisplayName("[JOB-01] 시급 10,010원으로 하루 50분이면 하루 급여는 원 미만을 올린 8,342원이다")
  void roundsUpBelowOneWon() {
    assertThat(JobPay.dailyWage(10_010, 50)).isEqualTo(8_342);
  }

  @Test
  @DisplayName("[JOB-01] 화면 미리보기와 같은 값: 쉬는 시간을 뺀 시간에 시급을 곱하고 원 미만은 올린다")
  void matchesPreview() {
    assertThat(dailyWage(12_000, "09:00", "13:00", 0)).isEqualTo(48_000);
    assertThat(dailyWage(10_010, "08:00", "16:50", 30)).isEqualTo(83_417);
    assertThat(dailyWage(5_000, "08:00", "17:00", 60)).isEqualTo(40_000);
  }

  private static int dailyWage(int hourlyWage, String start, String end, int restMinutes) {
    return JobPay.dailyWage(
        hourlyWage, JobPay.workMinutes(LocalTime.parse(start), LocalTime.parse(end), restMinutes));
  }
}
