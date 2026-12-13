package com.farmlink.seeker.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import com.farmlink.job.dto.DailyWage;
import com.farmlink.job.dto.JobInputRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record SeekerPostRequest(
    @NotBlank(message = REQUIRED)
        @Size(
            min = JobInputRules.TITLE_MIN,
            max = JobInputRules.TITLE_MAX,
            message = JobInputRules.TITLE_MESSAGE)
        String title,
    @NotBlank(message = REQUIRED) String regionCode,
    String workTypeCode,
    @NotNull(message = REQUIRED) @DailyWage(message = SeekerPostInputRules.DESIRED_WAGE_MESSAGE)
        Integer desiredWage,
    @NotNull(message = REQUIRED) List<@NotNull(message = REQUIRED) LocalDate> availableDates,
    @Size(max = SeekerPostInputRules.INTRO_MAX, message = SeekerPostInputRules.INTRO_MESSAGE)
        String intro) {}
