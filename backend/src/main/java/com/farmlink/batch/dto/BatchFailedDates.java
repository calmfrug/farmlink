package com.farmlink.batch.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

public record BatchFailedDates(@Schema(requiredMode = REQUIRED) List<LocalDate> targetDates) {}
