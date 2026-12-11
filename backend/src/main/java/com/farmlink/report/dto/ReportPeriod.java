package com.farmlink.report.dto;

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
@Constraint(validatedBy = ReportPeriod.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ReportPeriod {

  String message() default ReportInputRules.PERIOD_ORDER_MESSAGE;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<ReportPeriod, ReportSearchRequest> {
    @Override
    public boolean isValid(ReportSearchRequest value, ConstraintValidatorContext context) {
      if (outOfRange(value.from())) {
        return reject(context, "from", ReportInputRules.DATE_RANGE_MESSAGE);
      }
      if (outOfRange(value.to())) {
        return reject(context, "to", ReportInputRules.DATE_RANGE_MESSAGE);
      }
      if (value.from() == null || value.to() == null) {
        return true;
      }
      if (value.from().isAfter(value.to())) {
        return reject(context, "to", ReportInputRules.PERIOD_ORDER_MESSAGE);
      }
      if (ChronoUnit.DAYS.between(value.from(), value.to()) + 1
          > ReportInputRules.PERIOD_MAX_DAYS) {
        return reject(context, "to", ReportInputRules.PERIOD_MAX_MESSAGE);
      }
      return true;
    }

    private static boolean outOfRange(LocalDate date) {
      return date != null
          && (date.isBefore(ReportInputRules.DATE_MIN) || date.isAfter(ReportInputRules.DATE_MAX));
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
