package com.farmlink.member.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

public record TemporaryPassword(@Schema(requiredMode = REQUIRED) String temporaryPassword) {

  @Override
  public String toString() {
    return "TemporaryPassword[temporaryPassword=***]";
  }
}
