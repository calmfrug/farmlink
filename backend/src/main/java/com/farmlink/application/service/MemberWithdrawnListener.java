package com.farmlink.application.service;

import com.farmlink.member.domain.MemberWithdrawnEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
public class MemberWithdrawnListener {

  private final ApplicationService applicationService;

  public MemberWithdrawnListener(ApplicationService applicationService) {
    this.applicationService = applicationService;
  }

  @EventListener
  @Order(1)
  public void onWithdrawn(MemberWithdrawnEvent event) {
    applicationService.cancelAppliedOfWorker(event.memberId());
  }
}
