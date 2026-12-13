package com.farmlink.job.service;

import java.util.Collection;
import java.util.Set;

public interface OfferActivityChecker {

  boolean hasOfferedOffer(Long jobId);

  Set<Long> jobIdsWithOfferedOffer(Collection<Long> jobIds);
}
