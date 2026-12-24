package com.farmlink.job.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record JobFileItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String originalName,
    @Schema(requiredMode = REQUIRED) String contentType,
    @Schema(requiredMode = REQUIRED) long sizeBytes) {

  private static final String HIDDEN_NAME = "사진";

  public JobFileItem withoutOriginalName() {
    return new JobFileItem(id, HIDDEN_NAME, contentType, sizeBytes);
  }
}
