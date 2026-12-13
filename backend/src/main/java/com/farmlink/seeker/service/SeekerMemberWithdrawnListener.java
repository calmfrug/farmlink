package com.farmlink.seeker.service;

import com.farmlink.member.domain.MemberWithdrawnEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
public class SeekerMemberWithdrawnListener {

  private final JobOfferService jobOfferService;
  private final SeekerPostService seekerPostService;

  public SeekerMemberWithdrawnListener(
      JobOfferService jobOfferService, SeekerPostService seekerPostService) {
    this.jobOfferService = jobOfferService;
    this.seekerPostService = seekerPostService;
  }

  @EventListener
  @Order(2)
  public void onWithdrawn(MemberWithdrawnEvent event) {
    jobOfferService.cancelOfferedOfWorker(event.memberId());
    seekerPostService.closeOpenOfMember(event.memberId());
  }
}
