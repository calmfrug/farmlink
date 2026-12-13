package com.farmlink.job.service;

import java.util.Collection;
import java.util.Set;

final class NoOfferActivityChecker implements OfferActivityChecker {

  @Override
  public boolean hasOfferedOffer(Long jobId) {
    return false;
  }

  @Override
  public Set<Long> jobIdsWithOfferedOffer(Collection<Long> jobIds) {
    return Set.of();
  }
}
