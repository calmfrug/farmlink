package com.farmlink.seeker.service;

import com.farmlink.job.domain.JobCanceledEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
public class SeekerJobCanceledListener {

  private final JobOfferService jobOfferService;

  public SeekerJobCanceledListener(JobOfferService jobOfferService) {
    this.jobOfferService = jobOfferService;
  }

  @EventListener
  @Order(2)
  public void onJobCanceled(JobCanceledEvent event) {
    jobOfferService.cancelOfferedByJob(event.jobPostId());
  }
}
