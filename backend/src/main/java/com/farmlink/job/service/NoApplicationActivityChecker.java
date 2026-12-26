package com.farmlink.job.service;

import com.farmlink.job.dto.MyApplicationRef;
import com.farmlink.job.dto.PendingApplications;
import java.util.Collection;
import java.util.Map;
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
  public Map<Long, PendingApplications> pendingByJob(Collection<Long> jobIds) {
    return Map.of();
  }

  @Override
  public Optional<MyApplicationRef> findLatestOf(Long jobId, Long memberId) {
    return Optional.empty();
  }
}
