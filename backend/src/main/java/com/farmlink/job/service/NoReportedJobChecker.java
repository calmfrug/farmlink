package com.farmlink.job.service;

import java.util.Collection;
import java.util.Set;

final class NoReportedJobChecker implements ReportedJobChecker {

  @Override
  public boolean hasReport(Long jobId) {
    return false;
  }

  @Override
  public Set<Long> jobIdsWithReport(Collection<Long> jobIds) {
    return Set.of();
  }
}
