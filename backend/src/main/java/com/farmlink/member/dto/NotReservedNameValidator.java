package com.farmlink.member.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class NotReservedNameValidator implements ConstraintValidator<NotReservedName, String> {

  @Override
  public boolean isValid(String value, ConstraintValidatorContext context) {
    if (value == null
        || value.length() < MemberInputRules.NAME_MIN
        || value.length() > MemberInputRules.NAME_MAX) {
      return true;
    }
    return !MemberInputRules.isReservedName(value);
  }
}
