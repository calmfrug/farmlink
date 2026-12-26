package com.farmlink.seeker.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import com.farmlink.common.dto.PatchField;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.job.domain.WageType;
import com.farmlink.job.dto.JobInputRules;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public record SeekerPostUpdateRequest(
    PatchField<String> title,
    PatchField<String> regionCode,
    PatchField<String> workTypeCode,
    PatchField<Integer> desiredWage,
    PatchField<WageType> desiredWageType,
    PatchField<List<LocalDate>> availableDates,
    PatchField<String> intro) {

  public SeekerPostUpdateRequest {
    title = title == null ? PatchField.absent() : title;
    regionCode = regionCode == null ? PatchField.absent() : regionCode;
    workTypeCode = workTypeCode == null ? PatchField.absent() : workTypeCode;
    desiredWage = desiredWage == null ? PatchField.absent() : desiredWage;
    desiredWageType = desiredWageType == null ? PatchField.absent() : desiredWageType;
    availableDates = availableDates == null ? PatchField.absent() : availableDates;
    intro = intro == null ? PatchField.absent() : intro;
  }

  public boolean hasNoFields() {
    return title.isAbsent()
        && regionCode.isAbsent()
        && workTypeCode.isAbsent()
        && desiredWage.isAbsent()
        && desiredWageType.isAbsent()
        && availableDates.isAbsent()
        && intro.isAbsent();
  }

  public void validate() {
    List<FieldError> errors = new ArrayList<>();
    requireText(title, "title", errors);
    if (title.isValue() && !title.value().isBlank()) {
      int length = title.value().length();
      if (length < JobInputRules.TITLE_MIN || length > JobInputRules.TITLE_MAX) {
        errors.add(new FieldError("title", JobInputRules.TITLE_MESSAGE));
      }
    }
    requireText(regionCode, "regionCode", errors);
    if (desiredWage.isNull()) {
      errors.add(new FieldError("desiredWage", REQUIRED));
    }
    if (desiredWageType.isNull()) {
      errors.add(new FieldError("desiredWageType", REQUIRED));
    }
    if (desiredWage.isValue()
        && desiredWageType.isValue()
        && !SeekerPostInputRules.desiredWageAllowed(desiredWageType.value(), desiredWage.value())) {
      errors.add(
          new FieldError(
              "desiredWage", SeekerPostInputRules.desiredWageMessage(desiredWageType.value())));
    }
    if (availableDates.isNull()) {
      errors.add(new FieldError("availableDates", REQUIRED));
    }
    if (availableDates.isValue()) {
      List<LocalDate> dates = availableDates.value();
      for (int i = 0; i < dates.size(); i++) {
        if (dates.get(i) == null) {
          errors.add(new FieldError("availableDates[" + i + "]", REQUIRED));
        }
      }
    }
    if (intro.isValue() && intro.value().length() > SeekerPostInputRules.INTRO_MAX) {
      errors.add(new FieldError("intro", SeekerPostInputRules.INTRO_MESSAGE));
    }
    if (!errors.isEmpty()) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT, ErrorCode.INVALID_INPUT.message(), errors);
    }
  }

  private static void requireText(PatchField<String> field, String name, List<FieldError> errors) {
    if (field.isNull() || field.isValue() && field.value().isBlank()) {
      errors.add(new FieldError(name, REQUIRED));
    }
  }
}
