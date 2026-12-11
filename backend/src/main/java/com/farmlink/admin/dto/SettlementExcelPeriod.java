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

@Documented
@Constraint(validatedBy = SettlementExcelPeriod.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface SettlementExcelPeriod {

  String message() default ExcelInputRules.PERIOD_ORDER_MESSAGE;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<SettlementExcelPeriod, SettlementExcelRequest> {
    @Override
    public boolean isValid(SettlementExcelRequest value, ConstraintValidatorContext context) {
      if (outOfRange(value.from())) {
        return reject(context, "from", ExcelInputRules.DATE_RANGE_MESSAGE);
      }
      if (outOfRange(value.to())) {
        return reject(context, "to", ExcelInputRules.DATE_RANGE_MESSAGE);
      }
      if (value.from() != null && value.to() != null && value.from().isAfter(value.to())) {
        return reject(context, "to", ExcelInputRules.PERIOD_ORDER_MESSAGE);
      }
      return true;
    }

    private static boolean outOfRange(LocalDate date) {
      return date != null
          && (date.isBefore(ExcelInputRules.DATE_MIN) || date.isAfter(ExcelInputRules.DATE_MAX));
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
