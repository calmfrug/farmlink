package com.farmlink.application.service;

import com.farmlink.application.domain.ApplicationPolicy;
import com.farmlink.application.domain.PendingDateRow;
import com.farmlink.application.domain.PendingJobRow;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.job.dto.MyApplicationRef;
import com.farmlink.job.dto.PendingApplications;
import com.farmlink.job.service.ApplicationActivityChecker;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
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
  public Map<Long, PendingApplications> pendingByJob(Collection<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, Map<LocalDate, Integer>> countByDate =
        mapper.countPendingByDate(jobIds).stream()
            .collect(
                Collectors.groupingBy(
                    PendingDateRow::jobPostId,
                    Collectors.toMap(PendingDateRow::workDate, PendingDateRow::count)));
    return mapper.countPendingByJob(jobIds).stream()
        .collect(
            Collectors.toMap(
                PendingJobRow::jobPostId,
                row ->
                    new PendingApplications(
                        row.count(),
                        ApplicationPolicy.responseDeadline(
                            row.firstAppliedAt().toLocalDate(), row.firstWorkDate()),
                        countByDate.getOrDefault(row.jobPostId(), Map.of()))));
  }

  @Override
  public Optional<MyApplicationRef> findLatestOf(Long jobId, Long memberId) {
    return Optional.ofNullable(mapper.findLatestOf(jobId, memberId))
        .map(row -> new MyApplicationRef(row.id(), row.status(), mapper.findWorkDates(row.id())));
  }
}
