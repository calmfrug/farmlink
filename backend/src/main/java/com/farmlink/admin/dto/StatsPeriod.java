package com.farmlink.admin.dto;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Documented
@Constraint(validatedBy = StatsPeriod.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface StatsPeriod {

  String message() default StatsInputRules.PERIOD_ORDER_MESSAGE;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<StatsPeriod, StatsRequest> {
    @Override
    public boolean isValid(StatsRequest value, ConstraintValidatorContext context) {
      if (value == null) {
        return true;
      }
      if (outOfRange(value.from())) {
        return reject(context, "from", StatsInputRules.DATE_RANGE_MESSAGE);
      }
      if (outOfRange(value.to())) {
        return reject(context, "to", StatsInputRules.DATE_RANGE_MESSAGE);
      }
      if (value.from() == null || value.to() == null) {
        return true;
      }
      if (value.from().isAfter(value.to())) {
        return reject(context, "to", StatsInputRules.PERIOD_ORDER_MESSAGE);
      }
      if (ChronoUnit.DAYS.between(value.from(), value.to()) + 1 > StatsInputRules.PERIOD_MAX_DAYS) {
        return reject(context, "to", StatsInputRules.PERIOD_MAX_MESSAGE);
      }
      return true;
    }

    private static boolean outOfRange(LocalDate date) {
      return date != null
          && (date.isBefore(StatsInputRules.DATE_MIN) || date.isAfter(StatsInputRules.DATE_MAX));
    }

    private static boolean reject(
        ConstraintValidatorContext context, String field, String message) {
      context.disableDefaultConstraintViolation();
      context
          .buildConstraintViolationWithTemplate(message)
          .addPropertyNode(field)
          .addConstraintViolation();
      return false;
    }
  }
}
