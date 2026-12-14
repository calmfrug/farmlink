package com.farmlink.job.dto;

import com.farmlink.common.limits.LocationLimits;
import com.farmlink.job.domain.JobSort;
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
@Constraint(validatedBy = JobSearchBasePoint.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface JobSearchBasePoint {

  String message() default JobInputRules.REQUIRED;

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  class Validator implements ConstraintValidator<JobSearchBasePoint, JobSearchRequest> {
    @Override
    public boolean isValid(JobSearchRequest value, ConstraintValidatorContext context) {
      if (value == null) {
        return true;
      }
      if (value.lat() == null && value.lng() != null) {
        return reject(context, "lat", JobInputRules.REQUIRED);
      }
      if (value.lng() == null && value.lat() != null) {
        return reject(context, "lng", JobInputRules.REQUIRED);
      }
      if (value.lat() != null && !LocationLimits.latitudeInRange(value.lat())) {
        return reject(context, "lat", LocationLimits.LATITUDE_MESSAGE);
      }
      if (value.lng() != null && !LocationLimits.longitudeInRange(value.lng())) {
        return reject(context, "lng", LocationLimits.LONGITUDE_MESSAGE);
      }
      if (!JobSearchLocation.RADIUS_KM.contains(value.radiusKm())) {
        return reject(context, "radiusKm", JobInputRules.SEARCH_RADIUS_MESSAGE);
      }
      if (value.sort() == JobSort.distanceAsc && !value.hasBasePoint()) {
        return reject(context, "sort", JobInputRules.SEARCH_SORT_DISTANCE_MESSAGE);
      }
      return true;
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
