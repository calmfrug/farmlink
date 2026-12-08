package com.farmlink.member.dto;

import com.farmlink.common.dto.PatchField;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import java.util.List;
import java.util.regex.Pattern;

public record UpdateMemberRequest(
    PatchField<String> name, PatchField<String> phone, PatchField<String> regionCode) {

  private static final Pattern PHONE = Pattern.compile(MemberInputRules.PHONE_REGEX);

  public UpdateMemberRequest {
    name = name == null ? PatchField.absent() : name;
    phone = phone == null ? PatchField.absent() : phone;
    regionCode = regionCode == null ? PatchField.absent() : regionCode;
  }

  public void validate() {
    if (name.isNull() || name.isValue() && name.value().isBlank()) {
      throw invalid("name", MemberInputRules.REQUIRED);
    }
    if (name.isValue()) {
      int length = name.value().length();
      if (length < MemberInputRules.NAME_MIN || length > MemberInputRules.NAME_MAX) {
        throw invalid("name", MemberInputRules.NAME_MESSAGE);
      }
    }
    if (phone.isValue() && !PHONE.matcher(phone.value()).matches()) {
      throw invalid("phone", MemberInputRules.PHONE_MESSAGE);
    }
  }

  private static BusinessException invalid(String field, String message) {
    return new BusinessException(
        ErrorCode.INVALID_INPUT, message, List.of(new FieldError(field, message)));
  }
}
