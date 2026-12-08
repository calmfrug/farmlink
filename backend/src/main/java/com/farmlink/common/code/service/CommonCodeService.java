package com.farmlink.common.code.service;

import com.farmlink.common.code.dto.CodeItem;
import com.farmlink.common.code.mapper.CommonCodeMapper;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CommonCodeService {

  private static final String INVALID_CODE_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";

  private final CommonCodeMapper mapper;

  public CommonCodeService(CommonCodeMapper mapper) {
    this.mapper = mapper;
  }

  public List<CodeItem> listActive(String groupCode) {
    if (!mapper.existsGroup(groupCode)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return mapper.findActive(groupCode);
  }

  public void requireActive(String groupCode, String code, String field) {
    if (!mapper.existsActive(groupCode, code)) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT,
          ErrorCode.INVALID_INPUT.message(),
          List.of(new FieldError(field, INVALID_CODE_MESSAGE)));
    }
  }

  public String findNameIncludingInactive(String groupCode, String code) {
    return mapper.findNameIncludingInactive(groupCode, code);
  }
}
