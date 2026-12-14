package com.farmlink.job.dto;

import com.farmlink.common.validation.PeriodRules;
import com.farmlink.common.validation.SearchPeriod;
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
@Constraint(validatedBy = JobSearchPeriod.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface JobSearchPeriod {

  String message() default JobInputRules.SEARCH_DATE_RANGE_MESSAGE;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<JobSearchPeriod, SearchPeriod> {
    @Override
    public boolean isValid(SearchPeriod value, ConstraintValidatorContext context) {
      if (value == null) {
        return true;
      }
      if (PeriodRules.outOfRange(value.dateFrom())) {
        return reject(context, "dateFrom", JobInputRules.SEARCH_DATE_OUT_OF_RANGE_MESSAGE);
      }
      if (PeriodRules.outOfRange(value.dateTo())) {
        return reject(context, "dateTo", JobInputRules.SEARCH_DATE_OUT_OF_RANGE_MESSAGE);
      }
      if (value.dateFrom() == null
          || value.dateTo() == null
          || !value.dateFrom().isAfter(value.dateTo())) {
        return true;
      }
      return reject(context, "dateTo", JobInputRules.SEARCH_DATE_RANGE_MESSAGE);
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
