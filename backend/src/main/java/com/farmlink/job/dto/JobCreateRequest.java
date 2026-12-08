package com.farmlink.job.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@EndAfterStart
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
    @NotNull(message = REQUIRED) @JsonFormat(pattern = "HH:mm") LocalTime startTime,
    @NotNull(message = REQUIRED) @JsonFormat(pattern = "HH:mm") LocalTime endTime,
    @NotNull(message = REQUIRED)
        @Min(value = JobInputRules.HEADCOUNT_MIN, message = JobInputRules.HEADCOUNT_MESSAGE)
        @Max(value = JobInputRules.HEADCOUNT_MAX, message = JobInputRules.HEADCOUNT_MESSAGE)
        Integer headcount,
    @NotNull(message = REQUIRED)
        @Min(value = JobInputRules.DAILY_WAGE_MIN, message = JobInputRules.DAILY_WAGE_MESSAGE)
        @Max(value = JobInputRules.DAILY_WAGE_MAX, message = JobInputRules.DAILY_WAGE_MESSAGE)
        @WageUnit
        Integer dailyWage,
    @Size(max = JobInputRules.DESCRIPTION_MAX, message = JobInputRules.DESCRIPTION_MESSAGE)
        String description,
    @NotNull(message = REQUIRED) List<@NotNull(message = REQUIRED) LocalDate> workDates) {}
