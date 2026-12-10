package com.farmlink.common.rating;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class RatingAverage {

  private RatingAverage() {}

  public static Double of(long ratingSum, long reviewCount) {
    if (reviewCount == 0) {
      return null;
    }
    return BigDecimal.valueOf(ratingSum)
        .divide(BigDecimal.valueOf(reviewCount), 1, RoundingMode.HALF_UP)
        .doubleValue();
  }
}
