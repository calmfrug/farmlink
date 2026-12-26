package com.farmlink.job.service;

import com.farmlink.job.dto.MyApplicationRef;
import com.farmlink.job.dto.PendingApplications;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface ApplicationActivityChecker {

  boolean hasActiveApplication(Long jobId);

  boolean hasAnyApplication(Long jobId);

  Set<Long> jobIdsWithAnyApplication(Collection<Long> jobIds);

  Map<Long, PendingApplications> pendingByJob(Collection<Long> jobIds);

  Optional<MyApplicationRef> findLatestOf(Long jobId, Long memberId);
}
