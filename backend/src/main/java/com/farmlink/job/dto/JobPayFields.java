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
@Constraint(validatedBy = JobPayFields.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface JobPayFields {

  String message() default JobInputRules.REQUIRED;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<JobPayFields, JobCreateRequest> {
    @Override
    public boolean isValid(JobCreateRequest value, ConstraintValidatorContext context) {
      context.disableDefaultConstraintViolation();
      boolean valid = true;
      if (value.dailyWage() == null && value.hourlyWage() == null) {
        valid = reject(context, "dailyWage", JobInputRules.REQUIRED);
      }
      if (value.dailyWage() != null && value.hourlyWage() != null) {
        valid = reject(context, "dailyWage", JobInputRules.ONE_WAGE_MESSAGE);
      }
      if (value.hourlyWage() != null && !JobInputRules.hourlyWageAllowed(value.hourlyWage())) {
        valid = reject(context, "hourlyWage", JobInputRules.HOURLY_WAGE_MESSAGE);
      }
      if (!JobInputRules.restMinutesAllowed(value.restMinutes())) {
        valid = reject(context, "restMinutes", JobInputRules.REST_MINUTES_MESSAGE);
      }
      return valid;
    }

    private static boolean reject(
        ConstraintValidatorContext context, String field, String message) {
      context
          .buildConstraintViolationWithTemplate(message)
          .addPropertyNode(field)
          .addConstraintViolation();
      return false;
    }
  }
}
