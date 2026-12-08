package com.farmlink.job.service;

import com.farmlink.job.dto.MyApplicationRef;
import java.util.Optional;

public interface ApplicationActivityChecker {

  boolean hasActiveApplication(Long jobId);

  boolean hasAnyApplication(Long jobId);

  Optional<MyApplicationRef> findLatestOf(Long jobId, Long memberId);
}
