package com.farmlink.job.service;

import com.farmlink.job.dto.MyApplicationRef;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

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
  public Set<Long> jobIdsWithAnyApplication(Collection<Long> jobIds) {
    return Set.of();
  }

  @Override
  public Optional<MyApplicationRef> findLatestOf(Long jobId, Long memberId) {
    return Optional.empty();
  }
}
