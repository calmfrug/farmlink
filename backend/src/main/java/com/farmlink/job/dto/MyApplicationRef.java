package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

public record MyApplicationRef(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(
            requiredMode = REQUIRED,
            allowableValues = {
              "APPLIED",
              "ACCEPTED",
              "REJECTED",
              "CANCELED",
              "COMPLETED",
              "NO_SHOW"
            })
        String status,
    @Schema(requiredMode = REQUIRED) List<LocalDate> workDates) {}
