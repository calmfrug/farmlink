package com.farmlink.report.service;

import com.farmlink.job.service.ReportedJobChecker;
import com.farmlink.report.mapper.ReportMapper;
import java.util.Collection;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
class JobReportChecker implements ReportedJobChecker {

  private final ReportMapper mapper;

  JobReportChecker(ReportMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public boolean hasReport(Long jobId) {
    return mapper.existsByJobPost(jobId);
  }

  @Override
  public Set<Long> jobIdsWithReport(Collection<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return Set.of();
    }
    return Set.copyOf(mapper.findJobIdsWithReport(jobIds));
  }
}
