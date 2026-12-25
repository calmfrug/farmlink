package com.farmlink.member.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class NotReservedNameValidator implements ConstraintValidator<NotReservedName, String> {

  @Override
  public boolean isValid(String value, ConstraintValidatorContext context) {
    return value == null || !MemberInputRules.isReservedName(value);
  }
}
