package com.farmlink.application.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

public record ApplyRequest(
    @NotEmpty(message = REQUIRED) List<@NotNull(message = REQUIRED) LocalDate> workDates) {}
