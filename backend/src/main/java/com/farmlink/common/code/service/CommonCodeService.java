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

  /** 사용 중인 코드를 sort_order 순으로 돌려준다. 그룹이 사용 안 함이면 빈 목록, 없는 그룹이면 404다. */
  public List<CodeItem> listActive(String groupCode) {
    if (!mapper.existsGroup(groupCode)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return mapper.findActive(groupCode);
  }

  /** 요청 값으로 받은 코드를 검사한다. field는 오류에 담을 요청 필드 이름이다. */
  public void requireActive(String groupCode, String code, String field) {
    if (!mapper.existsActive(groupCode, code)) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT,
          ErrorCode.INVALID_INPUT.message(),
          List.of(new FieldError(field, INVALID_CODE_MESSAGE)));
    }
  }

  /** 저장된 코드의 표시 이름. 사용 안 함이 된 코드도 이름은 보여야 하므로 use_yn을 보지 않는다. */
  public String findName(String groupCode, String code) {
    return mapper.findName(groupCode, code);
  }
}
