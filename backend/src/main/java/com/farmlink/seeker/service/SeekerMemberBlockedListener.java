package com.farmlink.seeker.service;

import com.farmlink.report.domain.MemberBlockedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
public class SeekerMemberBlockedListener {

  private final JobOfferService jobOfferService;

  public SeekerMemberBlockedListener(JobOfferService jobOfferService) {
    this.jobOfferService = jobOfferService;
  }

  @EventListener
  @Order(2)
  public void onBlocked(MemberBlockedEvent event) {
    jobOfferService.cancelOfferedBetween(event.lowId(), event.highId());
  }
}
