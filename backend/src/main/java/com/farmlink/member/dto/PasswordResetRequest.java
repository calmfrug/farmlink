package com.farmlink.member.dto;

import com.farmlink.member.domain.EmailNormalizer;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PasswordResetRequest(
    @NotBlank(message = MemberInputRules.REQUIRED)
        @Email(message = MemberInputRules.EMAIL_MESSAGE)
        @Size(max = 100, message = MemberInputRules.EMAIL_MESSAGE)
        String email) {

  public PasswordResetRequest {
    email = EmailNormalizer.normalize(email);
  }
}
