package com.farmlink.application.service;

import com.farmlink.report.domain.MemberBlockedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class MemberBlockedListener {

  private final ApplicationService applicationService;

  public MemberBlockedListener(ApplicationService applicationService) {
    this.applicationService = applicationService;
  }

  @EventListener
  public void onBlocked(MemberBlockedEvent event) {
    applicationService.cancelAppliedBetween(event.lowId(), event.highId());
  }
}
