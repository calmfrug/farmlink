package com.farmlink.job.service;

import com.farmlink.job.dto.MyApplicationRef;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

public interface ApplicationActivityChecker {

  boolean hasActiveApplication(Long jobId);

  boolean hasAnyApplication(Long jobId);

  Set<Long> jobIdsWithAnyApplication(Collection<Long> jobIds);

  Optional<MyApplicationRef> findLatestOf(Long jobId, Long memberId);
}
