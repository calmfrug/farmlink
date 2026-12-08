package com.farmlink.member.dto;

import com.farmlink.common.dto.PatchField;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;

public record AdminMemberUpdateRequest(
    @Schema(
            minLength = MemberInputRules.NAME_MIN,
            maxLength = MemberInputRules.NAME_MAX,
            description = "null을 주면 400 INVALID_INPUT")
        PatchField<String> name,
    @Schema(pattern = MemberInputRules.PHONE_REGEX, description = "null이면 연락처를 지운다")
        PatchField<String> phone,
    @Schema(description = "REGION 공통코드. null이면 지역을 지운다") PatchField<String> regionCode,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            minLength = MemberInputRules.REASON_MIN,
            maxLength = MemberInputRules.REASON_MAX)
        String reason) {

  public AdminMemberUpdateRequest {
    name = name == null ? PatchField.absent() : name;
    phone = phone == null ? PatchField.absent() : phone;
    regionCode = regionCode == null ? PatchField.absent() : regionCode;
  }

  public void validate() {
    List<FieldError> errors = new ArrayList<>();
    UpdateMemberRequest.collectProfileErrors(name, phone, errors);
    if (reason == null || reason.isBlank()) {
      errors.add(new FieldError("reason", MemberInputRules.REQUIRED));
    } else if (reason.length() < MemberInputRules.REASON_MIN
        || reason.length() > MemberInputRules.REASON_MAX) {
      errors.add(new FieldError("reason", MemberInputRules.REASON_MESSAGE));
    }
    if (!errors.isEmpty()) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT, ErrorCode.INVALID_INPUT.message(), errors);
    }
  }
}
