package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.job.domain.AlertReason;
import com.farmlink.job.domain.Precipitation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record WeatherDay(
    @Schema(requiredMode = REQUIRED) LocalDate workDate,
    @Schema(nullable = true) Integer tempMin,
    @Schema(nullable = true) Integer tempMax,
    @Schema(nullable = true) Integer popMax,
    @Schema(requiredMode = REQUIRED) Precipitation precipitation,
    @Schema(nullable = true) BigDecimal windMax,
    @Schema(requiredMode = REQUIRED) List<AlertReason> alerts) {}
