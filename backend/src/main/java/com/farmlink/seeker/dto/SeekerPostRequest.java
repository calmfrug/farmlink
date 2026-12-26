package com.farmlink.seeker.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import com.farmlink.job.domain.WageType;
import com.farmlink.job.dto.JobInputRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

@SeekerWageFields
public record SeekerPostRequest(
    @NotBlank(message = REQUIRED)
        @Size(
            min = JobInputRules.TITLE_MIN,
            max = JobInputRules.TITLE_MAX,
            message = JobInputRules.TITLE_MESSAGE)
        String title,
    @NotBlank(message = REQUIRED) String regionCode,
    String workTypeCode,
    @NotNull(message = REQUIRED) Integer desiredWage,
    WageType desiredWageType,
    @NotNull(message = REQUIRED) List<@NotNull(message = REQUIRED) LocalDate> availableDates,
    @Size(max = SeekerPostInputRules.INTRO_MAX, message = SeekerPostInputRules.INTRO_MESSAGE)
        String intro) {

  public SeekerPostRequest {
    if (desiredWageType == null) desiredWageType = WageType.DAILY;
  }
}
