package com.farmlink.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.temporal.ChronoUnit;

public class ValidPeriodValidator implements ConstraintValidator<ValidPeriod, DatePeriod> {

  private boolean limitDays = true;
  private int maxDays = PeriodRules.PERIOD_MAX_DAYS;

  @Override
  public void initialize(ValidPeriod annotation) {
    limitDays = annotation.limitDays();
    maxDays = annotation.maxDays();
  }

  @Override
  public boolean isValid(DatePeriod value, ConstraintValidatorContext context) {
    if (value == null) {
      return true;
    }
    if (PeriodRules.outOfRange(value.from())) {
      return reject(context, "from", PeriodRules.DATE_RANGE_MESSAGE);
    }
    if (PeriodRules.outOfRange(value.to())) {
      return reject(context, "to", PeriodRules.DATE_RANGE_MESSAGE);
    }
    if (value.from() == null || value.to() == null) {
      return true;
    }
    if (value.from().isAfter(value.to())) {
      return reject(context, "to", PeriodRules.PERIOD_ORDER_MESSAGE);
    }
    if (limitDays && ChronoUnit.DAYS.between(value.from(), value.to()) + 1 > maxDays) {
      return reject(context, "to", PeriodRules.maxDaysMessage(maxDays));
    }
    return true;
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
