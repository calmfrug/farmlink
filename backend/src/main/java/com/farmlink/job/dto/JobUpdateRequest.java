package com.farmlink.job.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import com.farmlink.common.dto.PatchField;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.common.limits.LocationLimits;
import com.farmlink.common.limits.WorkDetailLimits;
import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

public record JobUpdateRequest(
    PatchField<String> title,
    PatchField<String> regionCode,
    PatchField<String> cropCode,
    PatchField<String> workTypeCode,
    PatchField<String> address,
    PatchField<BigDecimal> latitude,
    PatchField<BigDecimal> longitude,
    @JsonFormat(pattern = "HH:mm") PatchField<LocalTime> startTime,
    @JsonFormat(pattern = "HH:mm") PatchField<LocalTime> endTime,
    PatchField<Integer> restMinutes,
    PatchField<Integer> headcount,
    PatchField<Integer> dailyWage,
    PatchField<Integer> hourlyWage,
    PatchField<String> description,
    PatchField<String> workDetail,
    PatchField<List<LocalDate>> workDates) {

  private static final DailyWage.Validator DAILY_WAGE = new DailyWage.Validator();

  public JobUpdateRequest {
    title = title == null ? PatchField.absent() : title;
    regionCode = regionCode == null ? PatchField.absent() : regionCode;
    cropCode = cropCode == null ? PatchField.absent() : cropCode;
    workTypeCode = workTypeCode == null ? PatchField.absent() : workTypeCode;
    address = address == null ? PatchField.absent() : address;
    latitude = latitude == null ? PatchField.absent() : latitude;
    longitude = longitude == null ? PatchField.absent() : longitude;
    startTime = startTime == null ? PatchField.absent() : startTime;
    endTime = endTime == null ? PatchField.absent() : endTime;
    restMinutes = restMinutes == null ? PatchField.absent() : restMinutes;
    headcount = headcount == null ? PatchField.absent() : headcount;
    dailyWage = dailyWage == null ? PatchField.absent() : dailyWage;
    hourlyWage = hourlyWage == null ? PatchField.absent() : hourlyWage;
    description = description == null ? PatchField.absent() : description;
    workDetail = normalized(workDetail);
    workDates = workDates == null ? PatchField.absent() : workDates;
  }

  public boolean hasNoFields() {
    return !touchesDescription() && !touchesRestricted();
  }

  public boolean touchesDescription() {
    return !description.isAbsent();
  }

  public boolean touchesRestricted() {
    return !(title.isAbsent()
        && regionCode.isAbsent()
        && cropCode.isAbsent()
        && workTypeCode.isAbsent()
        && address.isAbsent()
        && latitude.isAbsent()
        && longitude.isAbsent()
        && startTime.isAbsent()
        && endTime.isAbsent()
        && restMinutes.isAbsent()
        && headcount.isAbsent()
        && dailyWage.isAbsent()
        && hourlyWage.isAbsent()
        && workDetail.isAbsent()
        && workDates.isAbsent());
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
    requireText(cropCode, "cropCode", errors);
    requireText(workTypeCode, "workTypeCode", errors);
    requireText(address, "address", errors);
    if (address.isValue()
        && !address.value().isBlank()
        && address.value().length() > JobInputRules.ADDRESS_MAX) {
      errors.add(new FieldError("address", JobInputRules.ADDRESS_MESSAGE));
    }
    requireValue(latitude, "latitude", errors);
    if (latitude.isValue() && !LocationLimits.latitudeInRange(latitude.value())) {
      errors.add(new FieldError("latitude", LocationLimits.LATITUDE_MESSAGE));
    }
    requireValue(longitude, "longitude", errors);
    if (longitude.isValue() && !LocationLimits.longitudeInRange(longitude.value())) {
      errors.add(new FieldError("longitude", LocationLimits.LONGITUDE_MESSAGE));
    }
    requireValue(startTime, "startTime", errors);
    requireValue(endTime, "endTime", errors);
    requireValue(restMinutes, "restMinutes", errors);
    if (restMinutes.isValue() && !JobInputRules.restMinutesAllowed(restMinutes.value())) {
      errors.add(new FieldError("restMinutes", JobInputRules.REST_MINUTES_MESSAGE));
    }
    requireValue(headcount, "headcount", errors);
    if (headcount.isValue()
        && (headcount.value() < JobInputRules.HEADCOUNT_MIN
            || headcount.value() > JobInputRules.HEADCOUNT_MAX)) {
      errors.add(new FieldError("headcount", JobInputRules.HEADCOUNT_MESSAGE));
    }
    requireValue(dailyWage, "dailyWage", errors);
    if (dailyWage.isValue() && hourlyWage.isValue()) {
      errors.add(new FieldError("dailyWage", JobInputRules.ONE_WAGE_MESSAGE));
    } else if (dailyWage.isValue() && !DAILY_WAGE.isValid(dailyWage.value(), null)) {
      errors.add(new FieldError("dailyWage", JobInputRules.DAILY_WAGE_MESSAGE));
    }
    requireValue(hourlyWage, "hourlyWage", errors);
    if (hourlyWage.isValue() && !JobInputRules.hourlyWageAllowed(hourlyWage.value())) {
      errors.add(new FieldError("hourlyWage", JobInputRules.HOURLY_WAGE_MESSAGE));
    }
    if (description.isValue() && description.value().length() > JobInputRules.DESCRIPTION_MAX) {
      errors.add(new FieldError("description", JobInputRules.DESCRIPTION_MESSAGE));
    }
    if (workDetail.isValue() && workDetail.value().length() > WorkDetailLimits.WORK_DETAIL_MAX) {
      errors.add(new FieldError("workDetail", WorkDetailLimits.WORK_DETAIL_MESSAGE));
    }
    requireValue(workDates, "workDates", errors);
    if (workDates.isValue()) {
      List<LocalDate> dates = workDates.value();
      for (int i = 0; i < dates.size(); i++) {
        if (dates.get(i) == null) {
          errors.add(new FieldError("workDates[" + i + "]", REQUIRED));
        }
      }
    }
    if (!errors.isEmpty()) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT, ErrorCode.INVALID_INPUT.message(), errors);
    }
  }

  private static PatchField<String> normalized(PatchField<String> field) {
    if (field == null) {
      return PatchField.absent();
    }
    return field.isValue() ? PatchField.of(WorkDetailLimits.normalize(field.value())) : field;
  }

  private static void requireText(PatchField<String> field, String name, List<FieldError> errors) {
    if (field.isNull() || field.isValue() && field.value().isBlank()) {
      errors.add(new FieldError(name, REQUIRED));
    }
  }

  private static void requireValue(PatchField<?> field, String name, List<FieldError> errors) {
    if (field.isNull()) {
      errors.add(new FieldError(name, REQUIRED));
    }
  }
}
