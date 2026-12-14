package com.farmlink.application.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import jakarta.validation.constraints.NotEmpty;
import java.time.LocalDate;
import java.util.List;

public record ApplyRequest(@NotEmpty(message = REQUIRED) List<LocalDate> workDates) {

  public ApplyRequest {
    if (workDates != null && workDates.stream().anyMatch(java.util.Objects::isNull)) {
      workDates = List.of();
    }
  }
}
