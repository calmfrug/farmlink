package com.farmlink.job.dto;

import com.farmlink.common.validation.SearchPeriod;
import com.farmlink.job.domain.JobSearchType;
import com.farmlink.job.domain.JobSort;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

@JobSearchPeriod
public record JobSearchRequest(
    @Size(max = JobInputRules.KEYWORD_MAX, message = JobInputRules.KEYWORD_MESSAGE) String keyword,
    JobSearchType searchType,
    String regionCode,
    String cropCode,
    String workTypeCode,
    LocalDate dateFrom,
    LocalDate dateTo,
    @Min(value = 0, message = JobInputRules.MIN_WAGE_MESSAGE) Integer minWage,
    JobSort sort)
    implements SearchPeriod {

  public JobSearchRequest {
    keyword = blankToNull(keyword == null ? null : keyword.strip());
    if (searchType == null) searchType = JobSearchType.all;
    regionCode = blankToNull(regionCode);
    cropCode = blankToNull(cropCode);
    workTypeCode = blankToNull(workTypeCode);
    if (sort == null) sort = JobSort.latest;
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
