package com.farmlink.admin.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record MonthlyStat(
    String month,
    String regionCode,
    String regionName,
    int postedCount,
    int headcountSum,
    int acceptedCount,
    int applicationCount,
    long settlementAmount) {

  public double matchRate() {
    if (headcountSum == 0) {
      return 0.0;
    }
    return BigDecimal.valueOf(acceptedCount)
        .multiply(BigDecimal.valueOf(100))
        .divide(BigDecimal.valueOf(headcountSum), 1, RoundingMode.HALF_UP)
        .doubleValue();
  }
}
