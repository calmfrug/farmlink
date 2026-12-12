package com.farmlink.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public class ValidPeriodValidator implements ConstraintValidator<ValidPeriod, DatePeriod> {

  private boolean limitDays = true;

  @Override
  public void initialize(ValidPeriod annotation) {
    limitDays = annotation.limitDays();
  }

  @Override
  public boolean isValid(DatePeriod value, ConstraintValidatorContext context) {
    if (value == null) {
      return true;
    }
    if (outOfRange(value.from())) {
      return reject(context, "from", PeriodRules.DATE_RANGE_MESSAGE);
    }
    if (outOfRange(value.to())) {
      return reject(context, "to", PeriodRules.DATE_RANGE_MESSAGE);
    }
    if (value.from() == null || value.to() == null) {
      return true;
    }
    if (value.from().isAfter(value.to())) {
      return reject(context, "to", PeriodRules.PERIOD_ORDER_MESSAGE);
    }
    if (limitDays
        && ChronoUnit.DAYS.between(value.from(), value.to()) + 1 > PeriodRules.PERIOD_MAX_DAYS) {
      return reject(context, "to", PeriodRules.PERIOD_MAX_MESSAGE);
    }
    return true;
  }

  private static boolean outOfRange(LocalDate date) {
    return date != null
        && (date.isBefore(PeriodRules.DATE_MIN) || date.isAfter(PeriodRules.DATE_MAX));
  }

  private static boolean reject(ConstraintValidatorContext context, String field, String message) {
    context.disableDefaultConstraintViolation();
    context
        .buildConstraintViolationWithTemplate(message)
        .addPropertyNode(field)
        .addConstraintViolation();
    return false;
  }
}
