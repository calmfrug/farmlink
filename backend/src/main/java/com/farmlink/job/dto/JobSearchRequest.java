package com.farmlink.job.dto;

import com.farmlink.common.validation.SearchPeriod;
import com.farmlink.job.domain.JobSearchType;
import com.farmlink.job.domain.JobSort;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

@JobSearchPeriod
public record JobSearchRequest(
    @Size(max = JobInputRules.KEYWORD_MAX, message = JobInputRules.KEYWORD_MESSAGE) String keyword,
    JobSearchType searchType,
    List<String> regionCode,
    List<String> cropCode,
    List<String> workTypeCode,
    LocalDate dateFrom,
    LocalDate dateTo,
    @Min(value = 0, message = JobInputRules.MIN_WAGE_MESSAGE) Integer minWage,
    JobSort sort)
    implements SearchPeriod {

  public JobSearchRequest {
    keyword = blankToNull(keyword == null ? null : keyword.strip());
    if (searchType == null) searchType = JobSearchType.all;
    regionCode = codes(regionCode);
    cropCode = codes(cropCode);
    workTypeCode = codes(workTypeCode);
    if (sort == null) sort = JobSort.latest;
  }

  public static List<String> codes(List<String> values) {
    if (values == null) return null;
    List<String> kept = values.stream().filter(v -> v != null && !v.isBlank()).distinct().toList();
    return kept.isEmpty() ? null : kept;
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
