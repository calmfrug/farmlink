package com.farmlink.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Constraint(validatedBy = ValidPeriodValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidPeriod {

  String message() default PeriodRules.PERIOD_ORDER_MESSAGE;

  boolean limitDays() default true;

  int maxDays() default PeriodRules.PERIOD_MAX_DAYS;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
