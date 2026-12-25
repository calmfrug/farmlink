package com.farmlink.application.service;

import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.service.WithdrawalGuard;
import org.springframework.stereotype.Component;

@Component
class ApplicationWithdrawalGuard implements WithdrawalGuard {

  private final ApplicationMapper mapper;

  ApplicationWithdrawalGuard(ApplicationMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public void check(Long memberId) {
    if (mapper.existsAcceptedOfApplicant(memberId) || mapper.existsAcceptedOfPoster(memberId)) {
      throw new BusinessException(ErrorCode.WITHDRAW_BLOCKED);
    }
  }
}
