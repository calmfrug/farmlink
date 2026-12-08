package com.farmlink.member.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;

public record ChangePasswordRequest(
    @NotEmpty(message = MemberInputRules.REQUIRED) String currentPassword,
    @NotEmpty(message = MemberInputRules.REQUIRED)
        @Pattern(
            regexp = MemberInputRules.PASSWORD_REGEX,
            message = MemberInputRules.PASSWORD_MESSAGE)
        String newPassword) {

  @Override
  public String toString() {
    return "ChangePasswordRequest[]";
  }
}
