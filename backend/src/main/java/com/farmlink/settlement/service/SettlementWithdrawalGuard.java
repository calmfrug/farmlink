package com.farmlink.settlement.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.service.WithdrawalGuard;
import com.farmlink.settlement.mapper.SettlementMapper;
import org.springframework.stereotype.Component;

@Component
class SettlementWithdrawalGuard implements WithdrawalGuard {

  private final SettlementMapper mapper;

  SettlementWithdrawalGuard(SettlementMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public void check(Long memberId) {
    if (mapper.existsUnpaidOfPoster(memberId)) {
      throw new BusinessException(ErrorCode.WITHDRAW_BLOCKED);
    }
  }
}
