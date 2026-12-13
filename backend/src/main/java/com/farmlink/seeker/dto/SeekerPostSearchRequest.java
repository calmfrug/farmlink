package com.farmlink.seeker.dto;

import com.farmlink.common.validation.InDateRange;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;

public record SeekerPostSearchRequest(
    String regionCode,
    String workTypeCode,
    @InDateRange LocalDate date,
    @Min(value = 0, message = SeekerPostInputRules.MAX_WAGE_MESSAGE) Integer maxWage) {

  public SeekerPostSearchRequest {
    regionCode = blankToNull(regionCode);
    workTypeCode = blankToNull(workTypeCode);
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
