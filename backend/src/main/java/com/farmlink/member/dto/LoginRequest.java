package com.farmlink.member.dto;

import com.farmlink.member.domain.EmailNormalizer;
import jakarta.validation.constraints.NotEmpty;

public record LoginRequest(
    @NotEmpty(message = REQUIRED) String email, @NotEmpty(message = REQUIRED) String password) {

  private static final String REQUIRED = "필수 항목이에요. 값을 입력하거나 골라 주세요.";

  public LoginRequest {
    email = EmailNormalizer.normalize(email);
  }

  @Override
  public String toString() {
    return "LoginRequest[]";
  }
}
