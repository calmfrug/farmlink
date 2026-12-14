package com.farmlink.seeker.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record JobOfferRequest(
    @NotNull(message = REQUIRED) Long jobPostId,
    @NotEmpty(message = REQUIRED) List<LocalDate> workDates,
    @Size(
            max = SeekerPostInputRules.OFFER_MESSAGE_MAX,
            message = SeekerPostInputRules.OFFER_MESSAGE_MESSAGE)
        String message) {

  public JobOfferRequest {
    if (workDates != null && workDates.stream().anyMatch(java.util.Objects::isNull)) {
      workDates = List.of();
    }
  }
}
