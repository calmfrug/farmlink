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
      if (value.from() == null || value.to() == null) {
        return true;
      }
      String message;
      if (value.from().isAfter(value.to())) {
        message = ReportInputRules.PERIOD_ORDER_MESSAGE;
      } else if (ChronoUnit.DAYS.between(value.from(), value.to()) + 1
          > ReportInputRules.PERIOD_MAX_DAYS) {
        message = ReportInputRules.PERIOD_MAX_MESSAGE;
      } else {
        return true;
      }
      context.disableDefaultConstraintViolation();
      context
          .buildConstraintViolationWithTemplate(message)
          .addPropertyNode("to")
          .addConstraintViolation();
      return false;
    }
  }
}
