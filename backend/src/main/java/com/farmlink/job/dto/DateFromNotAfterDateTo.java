package com.farmlink.job.dto;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Constraint(validatedBy = DateFromNotAfterDateTo.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface DateFromNotAfterDateTo {

  String message() default JobInputRules.SEARCH_DATE_RANGE_MESSAGE;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<DateFromNotAfterDateTo, JobSearchRequest> {
    @Override
    public boolean isValid(JobSearchRequest value, ConstraintValidatorContext context) {
      if (value.dateFrom() == null
          || value.dateTo() == null
          || !value.dateFrom().isAfter(value.dateTo())) {
        return true;
      }
      context.disableDefaultConstraintViolation();
      context
          .buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
          .addPropertyNode("dateTo")
          .addConstraintViolation();
      return false;
    }
  }
}
