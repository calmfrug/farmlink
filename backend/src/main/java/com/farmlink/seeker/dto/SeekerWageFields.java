package com.farmlink.seeker.dto;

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
@Constraint(validatedBy = SeekerWageFields.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface SeekerWageFields {

  String message() default SeekerPostInputRules.DESIRED_WAGE_MESSAGE;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<SeekerWageFields, SeekerPostRequest> {
    @Override
    public boolean isValid(SeekerPostRequest value, ConstraintValidatorContext context) {
      if (value.desiredWage() == null
          || value.desiredWageType() == null
          || SeekerPostInputRules.desiredWageAllowed(
              value.desiredWageType(), value.desiredWage())) {
        return true;
      }
      context.disableDefaultConstraintViolation();
      context
          .buildConstraintViolationWithTemplate(
              SeekerPostInputRules.desiredWageMessage(value.desiredWageType()))
          .addPropertyNode("desiredWage")
          .addConstraintViolation();
      return false;
    }
  }
}
