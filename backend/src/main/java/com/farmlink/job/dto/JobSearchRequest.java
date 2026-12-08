package com.farmlink.job.dto;

import com.farmlink.job.domain.JobSort;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;

@DateFromNotAfterDateTo
public record JobSearchRequest(
    String regionCode,
    String cropCode,
    String workTypeCode,
    LocalDate dateFrom,
    LocalDate dateTo,
    @Min(value = 0, message = JobInputRules.MIN_WAGE_MESSAGE) Integer minWage,
    JobSort sort) {

  public JobSearchRequest {
    regionCode = blankToNull(regionCode);
    cropCode = blankToNull(cropCode);
    workTypeCode = blankToNull(workTypeCode);
    if (sort == null) sort = JobSort.latest;
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
