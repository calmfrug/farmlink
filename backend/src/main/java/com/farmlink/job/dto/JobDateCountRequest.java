package com.farmlink.job.dto;

import com.farmlink.common.validation.DatePeriod;
import com.farmlink.common.validation.ValidPeriod;
import com.farmlink.job.domain.JobSearchType;
import com.farmlink.job.domain.WageType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@ValidPeriod(maxDays = JobInputRules.DATE_COUNT_DAYS_MAX)
@JobSearchBasePoint
public record JobDateCountRequest(
    @NotNull(message = JobInputRules.REQUIRED) LocalDate from,
    @NotNull(message = JobInputRules.REQUIRED) LocalDate to,
    @Size(max = JobInputRules.KEYWORD_MAX, message = JobInputRules.KEYWORD_MESSAGE) String keyword,
    JobSearchType searchType,
    List<String> regionCode,
    List<String> cropCode,
    List<String> workTypeCode,
    @Min(value = 0, message = JobInputRules.MIN_WAGE_MESSAGE) Integer minWage,
    WageType wageType,
    BigDecimal lat,
    BigDecimal lng,
    Integer radiusKm)
    implements DatePeriod, BasePointSearch {

  public JobDateCountRequest {
    keyword = JobSearchRequest.stripToNull(keyword);
    if (radiusKm == null) radiusKm = JobSearchLocation.DEFAULT_RADIUS_KM;
  }

  public JobSearchRequest toSearch() {
    return new JobSearchRequest(
        keyword,
        searchType,
        regionCode,
        cropCode,
        workTypeCode,
        from,
        to,
        minWage,
        wageType,
        lat,
        lng,
        radiusKm,
        null);
  }
}
