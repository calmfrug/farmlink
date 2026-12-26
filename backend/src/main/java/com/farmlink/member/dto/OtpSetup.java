package com.farmlink.member.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record OtpSetup(
    @Schema(requiredMode = REQUIRED) String secret,
    @Schema(requiredMode = REQUIRED) String otpauthUri) {

  @Override
  public String toString() {
    return "OtpSetup[secret=***]";
  }
}
