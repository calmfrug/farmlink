package com.farmlink.job.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.member.service.WithdrawalGuard;
import org.springframework.stereotype.Component;

@Component
class JobWithdrawalGuard implements WithdrawalGuard {

  private final JobMapper mapper;

  JobWithdrawalGuard(JobMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public void check(Long memberId) {
    if (mapper.existsInProgressByPoster(memberId)) {
      throw new BusinessException(ErrorCode.WITHDRAW_BLOCKED);
    }
  }
}
