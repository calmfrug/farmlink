package com.farmlink.application.service;

import com.farmlink.job.domain.JobCanceledEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
public class JobCanceledListener {

  private final ApplicationService applicationService;

  public JobCanceledListener(ApplicationService applicationService) {
    this.applicationService = applicationService;
  }

  @EventListener
  @Order(1)
  public void onJobCanceled(JobCanceledEvent event) {
    applicationService.cancelAllByJob(
        event.jobPostId(), event.canceledAt(), event.reason(), event.hidden());
  }
}
