package com.farmlink.job.service;

import java.util.Collection;
import java.util.Set;

public interface ReportedJobChecker {

  boolean hasReport(Long jobId);

  Set<Long> jobIdsWithReport(Collection<Long> jobIds);
}
