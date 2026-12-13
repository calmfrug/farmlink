package com.farmlink.common.code.service;

import com.farmlink.common.code.dto.CodeCreateRequest;
import com.farmlink.common.code.dto.CodeItem;
import com.farmlink.common.code.dto.CodeUpdateRequest;
import com.farmlink.common.code.mapper.CommonCodeMapper;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CommonCodeService {

  private static final String INVALID_CODE_MESSAGE = "선택할 수 없는 값이에요. 목록에서 다시 골라 주세요.";

  private static final String REPORT_REASON = "REPORT_REASON";
  private static final String DUPLICATE_CODE = "이미 있는 코드예요. 다른 코드를 입력해 주세요.";

  private final CommonCodeMapper mapper;

  public CommonCodeService(CommonCodeMapper mapper) {
    this.mapper = mapper;
  }

  public List<CodeItem> listActive(String groupCode) {
    requireGroup(groupCode);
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

  public List<CodeItem> listAll(String groupCode) {
    requireGroup(groupCode);
    return mapper.findAll(groupCode);
  }

  @Transactional
  public CodeItem create(String groupCode, CodeCreateRequest request) {
    requireGroup(groupCode);
    requireEditable(groupCode);
    try {
      mapper.insert(groupCode, request.code(), request.codeName(), request.sortOrder());
    } catch (DuplicateKeyException e) {
      throw new BusinessException(
          ErrorCode.DUPLICATE, DUPLICATE_CODE, List.of(new FieldError("code", DUPLICATE_CODE)));
    }
    return mapper.findOne(groupCode, request.code());
  }

  @Transactional
  public CodeItem update(String groupCode, String code, CodeUpdateRequest request) {
    request.validate();
    CodeItem current = mapper.findOneForUpdate(groupCode, code);
    if (current == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    requireEditable(groupCode);
    String codeName =
        request.codeName().isValue() ? request.codeName().value() : current.codeName();
    int sortOrder =
        request.sortOrder().isValue() ? request.sortOrder().value() : current.sortOrder();
    String useYn = request.useYn().isValue() ? request.useYn().value() : current.useYn();
    CodeItem changed = new CodeItem(groupCode, code, codeName, sortOrder, useYn);
    if (changed.equals(current)) {
      return current;
    }
    mapper.update(groupCode, code, codeName, sortOrder, useYn);
    return changed;
  }

  private void requireGroup(String groupCode) {
    if (!mapper.existsGroup(groupCode)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
  }

  private static void requireEditable(String groupCode) {
    if (REPORT_REASON.equals(groupCode)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }
}
