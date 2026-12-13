package com.farmlink.application.service;

import com.farmlink.member.domain.MemberSuspendedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
public class MemberSuspendedListener {

  private final ApplicationService applicationService;

  public MemberSuspendedListener(ApplicationService applicationService) {
    this.applicationService = applicationService;
  }

  @EventListener
  @Order(1)
  public void onSuspended(MemberSuspendedEvent event) {
    applicationService.cancelAppliedByMember(event.memberId());
  }
}
