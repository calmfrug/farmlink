package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.List;

public record MyOpenDates(
    @Schema(nullable = true) Long jobPostId,
    @Schema(nullable = true) String jobTitle,
    @Schema(requiredMode = REQUIRED) List<LocalDate> dates) {

  public static final MyOpenDates NONE = new MyOpenDates(null, null, List.of());
}
