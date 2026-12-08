package com.farmlink.common.code.dto;

import com.farmlink.common.dto.PatchField;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;

public record CodeUpdateRequest(
    @Schema(
            minLength = CodeInputRules.CODE_NAME_MIN,
            maxLength = CodeInputRules.CODE_NAME_MAX,
            description = "null을 주면 400 INVALID_INPUT")
        PatchField<String> codeName,
    @Schema(minimum = "0", description = "null을 주면 400 INVALID_INPUT")
        PatchField<Integer> sortOrder,
    @Schema(
            allowableValues = {"Y", "N"},
            description = "null을 주면 400 INVALID_INPUT")
        PatchField<String> useYn) {

  public CodeUpdateRequest {
    codeName = codeName == null ? PatchField.absent() : codeName;
    sortOrder = sortOrder == null ? PatchField.absent() : sortOrder;
    useYn = useYn == null ? PatchField.absent() : useYn;
  }

  public void validate() {
    List<FieldError> errors = new ArrayList<>();
    if (codeName.isNull() || codeName.isValue() && codeName.value().isBlank()) {
      errors.add(new FieldError("codeName", CodeInputRules.REQUIRED));
    } else if (codeName.isValue() && codeName.value().length() > CodeInputRules.CODE_NAME_MAX) {
      errors.add(new FieldError("codeName", CodeInputRules.CODE_NAME_MESSAGE));
    }
    if (sortOrder.isNull()) {
      errors.add(new FieldError("sortOrder", CodeInputRules.REQUIRED));
    } else if (sortOrder.isValue() && sortOrder.value() < 0) {
      errors.add(new FieldError("sortOrder", CodeInputRules.SORT_ORDER_MESSAGE));
    }
    if (useYn.isNull()) {
      errors.add(new FieldError("useYn", CodeInputRules.REQUIRED));
    } else if (useYn.isValue() && !List.of("Y", "N").contains(useYn.value())) {
      errors.add(new FieldError("useYn", CodeInputRules.USE_YN_MESSAGE));
    }
    if (!errors.isEmpty()) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT, ErrorCode.INVALID_INPUT.message(), errors);
    }
  }
}
