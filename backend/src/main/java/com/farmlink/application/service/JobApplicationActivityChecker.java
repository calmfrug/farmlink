package com.farmlink.application.service;

import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.job.dto.MyApplicationRef;
import com.farmlink.job.service.ApplicationActivityChecker;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
class JobApplicationActivityChecker implements ApplicationActivityChecker {

  private final ApplicationMapper mapper;

  JobApplicationActivityChecker(ApplicationMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public boolean hasActiveApplication(Long jobId) {
    return mapper.existsActiveOfJob(jobId);
  }

  @Override
  public boolean hasAnyApplication(Long jobId) {
    return mapper.existsAny(jobId);
  }

  @Override
  public Set<Long> jobIdsWithAnyApplication(Collection<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return Set.of();
    }
    return Set.copyOf(mapper.findJobIdsWithAny(jobIds));
  }

  @Override
  public Optional<MyApplicationRef> findLatestOf(Long jobId, Long memberId) {
    return Optional.ofNullable(mapper.findLatestOf(jobId, memberId))
        .map(row -> new MyApplicationRef(row.id(), row.status(), mapper.findWorkDates(row.id())));
  }
}
