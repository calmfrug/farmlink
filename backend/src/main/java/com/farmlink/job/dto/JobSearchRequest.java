package com.farmlink.job.dto;

import com.farmlink.common.validation.SearchPeriod;
import com.farmlink.job.domain.JobSearchType;
import com.farmlink.job.domain.JobSort;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;

@JobSearchPeriod
@JobSearchBasePoint
public record JobSearchRequest(
    @Size(max = JobInputRules.KEYWORD_MAX, message = JobInputRules.KEYWORD_MESSAGE) String keyword,
    JobSearchType searchType,
    List<String> regionCode,
    List<String> cropCode,
    List<String> workTypeCode,
    LocalDate dateFrom,
    LocalDate dateTo,
    @Min(value = 0, message = JobInputRules.MIN_WAGE_MESSAGE) Integer minWage,
    BigDecimal lat,
    BigDecimal lng,
    Integer radiusKm,
    JobSort sort)
    implements SearchPeriod {

  private static final Pattern FULLTEXT_ELIGIBLE = Pattern.compile("[가-힣0-9]{2,}( +[가-힣0-9]{2,})*");

  public JobSearchRequest {
    keyword = blankToNull(keyword == null ? null : keyword.strip());
    if (searchType == null) searchType = JobSearchType.all;
    regionCode = codes(regionCode);
    cropCode = codes(cropCode);
    workTypeCode = codes(workTypeCode);
    if (sort == null) sort = JobSort.latest;
    if (radiusKm == null) radiusKm = JobSearchLocation.DEFAULT_RADIUS_KM;
  }

  public boolean hasBasePoint() {
    return lat != null && lng != null;
  }

  public String fulltextPhrase() {
    if (keyword == null || !FULLTEXT_ELIGIBLE.matcher(keyword).matches()) {
      return null;
    }
    return "\"" + keyword + "\"";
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
