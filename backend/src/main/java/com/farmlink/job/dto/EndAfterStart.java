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
@Constraint(validatedBy = EndAfterStart.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface EndAfterStart {

  String message() default JobInputRules.END_TIME_MESSAGE;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<EndAfterStart, JobCreateRequest> {
    @Override
    public boolean isValid(JobCreateRequest value, ConstraintValidatorContext context) {
      if (value.startTime() == null || value.endTime() == null) {
        return true;
      }
      if (value.startTime().isBefore(value.endTime())) {
        return true;
      }
      context.disableDefaultConstraintViolation();
      context
          .buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
          .addPropertyNode("endTime")
          .addConstraintViolation();
      return false;
    }
  }
}
