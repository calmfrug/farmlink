package com.farmlink.job.service;

import com.farmlink.job.dto.MyApplicationRef;
import java.util.Optional;

final class NoApplicationActivityChecker implements ApplicationActivityChecker {

  @Override
  public boolean hasActiveApplication(Long jobId) {
    return false;
  }

  @Override
  public boolean hasAnyApplication(Long jobId) {
    return false;
  }

  @Override
  public Optional<MyApplicationRef> findLatestOf(Long jobId, Long memberId) {
    return Optional.empty();
  }
}
