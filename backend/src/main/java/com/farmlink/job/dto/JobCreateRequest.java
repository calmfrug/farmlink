package com.farmlink.job.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import com.farmlink.common.limits.LocationLimits;
import com.farmlink.common.limits.WorkDetailLimits;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@JobPayFields
public record JobCreateRequest(
    @NotBlank(message = REQUIRED)
        @Size(
            min = JobInputRules.TITLE_MIN,
            max = JobInputRules.TITLE_MAX,
            message = JobInputRules.TITLE_MESSAGE)
        String title,
    @NotBlank(message = REQUIRED) String regionCode,
    @NotBlank(message = REQUIRED) String cropCode,
    @NotBlank(message = REQUIRED) String workTypeCode,
    @NotBlank(message = REQUIRED)
        @Size(max = JobInputRules.ADDRESS_MAX, message = JobInputRules.ADDRESS_MESSAGE)
        String address,
    @NotNull(message = REQUIRED)
        @DecimalMin(value = LocationLimits.LATITUDE_MIN, message = LocationLimits.LATITUDE_MESSAGE)
        @DecimalMax(value = LocationLimits.LATITUDE_MAX, message = LocationLimits.LATITUDE_MESSAGE)
        BigDecimal latitude,
    @NotNull(message = REQUIRED)
        @DecimalMin(
            value = LocationLimits.LONGITUDE_MIN,
            message = LocationLimits.LONGITUDE_MESSAGE)
        @DecimalMax(
            value = LocationLimits.LONGITUDE_MAX,
            message = LocationLimits.LONGITUDE_MESSAGE)
        BigDecimal longitude,
    @NotNull(message = REQUIRED) @JsonFormat(pattern = "HH:mm") LocalTime startTime,
    @NotNull(message = REQUIRED) @JsonFormat(pattern = "HH:mm") LocalTime endTime,
    Integer restMinutes,
    @NotNull(message = REQUIRED)
        @Min(value = JobInputRules.HEADCOUNT_MIN, message = JobInputRules.HEADCOUNT_MESSAGE)
        @Max(value = JobInputRules.HEADCOUNT_MAX, message = JobInputRules.HEADCOUNT_MESSAGE)
        Integer headcount,
    @DailyWage Integer dailyWage,
    Integer hourlyWage,
    @Size(max = JobInputRules.DESCRIPTION_MAX, message = JobInputRules.DESCRIPTION_MESSAGE)
        String description,
    @Size(max = WorkDetailLimits.WORK_DETAIL_MAX, message = WorkDetailLimits.WORK_DETAIL_MESSAGE)
        String workDetail,
    @NotNull(message = REQUIRED) List<@NotNull(message = REQUIRED) LocalDate> workDates) {

  public JobCreateRequest {
    restMinutes = restMinutes == null ? 0 : restMinutes;
    workDetail = WorkDetailLimits.normalize(workDetail);
  }
}
