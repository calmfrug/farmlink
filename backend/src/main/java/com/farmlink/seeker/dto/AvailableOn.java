package com.farmlink.seeker.dto;

import com.farmlink.common.validation.PeriodRules;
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
import java.util.List;

@Documented
@Constraint(validatedBy = AvailableOn.Validator.class)
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AvailableOn {

  String message() default PeriodRules.DATE_RANGE_MESSAGE;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<AvailableOn, List<LocalDate>> {
    @Override
    public boolean isValid(List<LocalDate> dates, ConstraintValidatorContext context) {
      if (dates == null) {
        return true;
      }
      if (dates.size() <= SeekerPostInputRules.AVAILABLE_ON_MAX) {
        return dates.stream().noneMatch(PeriodRules::outOfRange);
      }
      context.disableDefaultConstraintViolation();
      context
          .buildConstraintViolationWithTemplate(SeekerPostInputRules.AVAILABLE_ON_MESSAGE)
          .addConstraintViolation();
      return false;
    }
  }
}
