package com.farmlink.seeker.service;

import com.farmlink.member.domain.MemberSuspendedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
public class SeekerMemberSuspendedListener {

  private final JobOfferService jobOfferService;

  public SeekerMemberSuspendedListener(JobOfferService jobOfferService) {
    this.jobOfferService = jobOfferService;
  }

  @EventListener
  @Order(2)
  public void onSuspended(MemberSuspendedEvent event) {
    jobOfferService.cancelOfferedByMember(event.memberId());
  }
}
