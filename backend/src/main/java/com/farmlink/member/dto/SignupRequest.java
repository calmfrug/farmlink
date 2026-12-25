package com.farmlink.member.dto;

import static com.farmlink.member.dto.MemberInputRules.REQUIRED;

import com.farmlink.member.domain.EmailNormalizer;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SignupRequest(
    @NotBlank(message = REQUIRED)
        @Email(message = MemberInputRules.EMAIL_MESSAGE)
        @Size(max = MemberInputRules.EMAIL_MAX, message = MemberInputRules.EMAIL_MESSAGE)
        @Pattern(
            regexp = MemberInputRules.EMAIL_PRINTABLE_ASCII_NOT_WITHDRAWN_DOMAIN_REGEX,
            message = MemberInputRules.EMAIL_MESSAGE)
        String email,
    @NotBlank(message = REQUIRED)
        @Pattern(
            regexp = MemberInputRules.PASSWORD_REGEX,
            message = MemberInputRules.PASSWORD_MESSAGE)
        String password,
    @NotBlank(message = REQUIRED)
        @Size(
            min = MemberInputRules.NAME_MIN,
            max = MemberInputRules.NAME_MAX,
            message = MemberInputRules.NAME_MESSAGE)
        @NotReservedName
        String name,
    @NotBlank(message = REQUIRED)
        @Pattern(regexp = MemberInputRules.PHONE_REGEX, message = MemberInputRules.PHONE_MESSAGE)
        String phone,
    String regionCode,
    @NotNull(message = REQUIRED) @AssertTrue(message = MemberInputRules.TERMS_MESSAGE)
        Boolean agreeTerms,
    @NotNull(message = REQUIRED) @AssertTrue(message = MemberInputRules.PRIVACY_MESSAGE)
        Boolean agreePrivacy) {

  public SignupRequest {
    email = EmailNormalizer.normalize(email);
  }

  @Override
  public String toString() {
    return "SignupRequest[email=%s, name=%s, regionCode=%s]".formatted(email, name, regionCode);
  }
}
