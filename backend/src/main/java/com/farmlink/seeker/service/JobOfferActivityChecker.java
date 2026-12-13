package com.farmlink.seeker.service;

import com.farmlink.job.service.OfferActivityChecker;
import com.farmlink.seeker.mapper.JobOfferMapper;
import java.util.Collection;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
class JobOfferActivityChecker implements OfferActivityChecker {

  private final JobOfferMapper mapper;

  JobOfferActivityChecker(JobOfferMapper mapper) {
    this.mapper = mapper;
  }

  @Override
  public boolean hasOfferedOffer(Long jobId) {
    return mapper.existsOfferedOfJob(jobId);
  }

  @Override
  public Set<Long> jobIdsWithOfferedOffer(Collection<Long> jobIds) {
    if (jobIds.isEmpty()) {
      return Set.of();
    }
    return Set.copyOf(mapper.findJobIdsWithOffered(jobIds));
  }
}
