package com.farmlink.member.dto;

import com.farmlink.common.dto.PatchField;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public record UpdateMemberRequest(
    @Schema(
            minLength = MemberInputRules.NAME_MIN,
            maxLength = MemberInputRules.NAME_MAX,
            description = "null을 주면 400 INVALID_INPUT")
        PatchField<String> name,
    @Schema(pattern = MemberInputRules.PHONE_REGEX, description = "null이면 연락처를 지운다")
        PatchField<String> phone,
    @Schema(description = "REGION 공통코드. null이면 지역을 지운다") PatchField<String> regionCode) {

  private static final Pattern PHONE = Pattern.compile(MemberInputRules.PHONE_REGEX);

  public UpdateMemberRequest {
    name = name == null ? PatchField.absent() : name;
    phone = phone == null ? PatchField.absent() : phone;
    regionCode = regionCode == null ? PatchField.absent() : regionCode;
  }

  public void validate() {
    List<FieldError> errors = new ArrayList<>();
    collectProfileErrors(name, phone, errors);
    if (!errors.isEmpty()) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT, ErrorCode.INVALID_INPUT.message(), errors);
    }
  }

  static void collectProfileErrors(
      PatchField<String> name, PatchField<String> phone, List<FieldError> errors) {
    if (name.isNull() || name.isValue() && name.value().isBlank()) {
      errors.add(new FieldError("name", MemberInputRules.REQUIRED));
    } else if (name.isValue()) {
      int length = name.value().length();
      if (length < MemberInputRules.NAME_MIN || length > MemberInputRules.NAME_MAX) {
        errors.add(new FieldError("name", MemberInputRules.NAME_MESSAGE));
      } else if (MemberInputRules.isReservedName(name.value())) {
        errors.add(new FieldError("name", MemberInputRules.RESERVED_NAME_MESSAGE));
      }
    }
    if (phone.isValue() && !PHONE.matcher(phone.value()).matches()) {
      errors.add(new FieldError("phone", MemberInputRules.PHONE_MESSAGE));
    }
  }
}
