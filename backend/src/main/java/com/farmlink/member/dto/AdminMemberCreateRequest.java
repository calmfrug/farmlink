package com.farmlink.member.dto;

import static com.farmlink.member.dto.MemberInputRules.REQUIRED;

import com.farmlink.member.domain.EmailNormalizer;
import com.farmlink.member.domain.MemberType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminMemberCreateRequest(
    @NotBlank(message = REQUIRED)
        @Email(message = MemberInputRules.EMAIL_MESSAGE)
        @Size(max = 100, message = MemberInputRules.EMAIL_MESSAGE)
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
    @NotNull(message = REQUIRED) MemberType memberType,
    @NotBlank(message = REQUIRED)
        @Size(
            min = MemberInputRules.REASON_MIN,
            max = MemberInputRules.REASON_MAX,
            message = MemberInputRules.REASON_MESSAGE)
        String reason) {

  public AdminMemberCreateRequest {
    email = EmailNormalizer.normalize(email);
  }

  @Override
  public String toString() {
    return "AdminMemberCreateRequest[email=%s, name=%s, regionCode=%s, memberType=%s]"
        .formatted(email, name, regionCode, memberType);
  }
}
