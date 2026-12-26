package com.farmlink.seeker.dto;

import com.farmlink.common.validation.SearchPeriod;
import com.farmlink.job.domain.WageType;
import com.farmlink.job.dto.JobInputRules;
import com.farmlink.job.dto.JobSearchPeriod;
import com.farmlink.job.dto.JobSearchRequest;
import com.farmlink.seeker.domain.SeekerSearchType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

@JobSearchPeriod
public record SeekerPostSearchRequest(
    @Size(max = JobInputRules.KEYWORD_MAX, message = JobInputRules.KEYWORD_MESSAGE) String keyword,
    SeekerSearchType searchType,
    List<String> regionCode,
    List<String> workTypeCode,
    LocalDate dateFrom,
    LocalDate dateTo,
    @Min(value = 0, message = SeekerPostInputRules.MAX_WAGE_MESSAGE) Integer maxWage,
    WageType wageType,
    @Size(
            max = SeekerPostInputRules.AVAILABLE_ON_MAX,
            message = SeekerPostInputRules.AVAILABLE_ON_MESSAGE)
        @AvailableOn
        List<LocalDate> availableOn)
    implements SearchPeriod {

  public SeekerPostSearchRequest {
    keyword = blankToNull(keyword == null ? null : keyword.strip());
    if (searchType == null) searchType = SeekerSearchType.all;
    if (wageType == null && maxWage != null) wageType = WageType.DAILY;
    regionCode = JobSearchRequest.codes(regionCode);
    workTypeCode = JobSearchRequest.codes(workTypeCode);
    availableOn = dates(availableOn);
  }

  public boolean hasCondition() {
    return Stream.of(
            keyword, regionCode, workTypeCode, dateFrom, dateTo, maxWage, wageType, availableOn)
        .anyMatch(Objects::nonNull);
  }

  private static List<LocalDate> dates(List<LocalDate> values) {
    if (values == null) return null;
    List<LocalDate> kept = values.stream().filter(Objects::nonNull).distinct().toList();
    return kept.isEmpty() ? null : kept;
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }
}
