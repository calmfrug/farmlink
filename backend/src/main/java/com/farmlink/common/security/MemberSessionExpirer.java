package com.farmlink.common.security;

import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Component;

@Component
public class MemberSessionExpirer {

  private final SessionRegistry sessionRegistry;

  public MemberSessionExpirer(SessionRegistry sessionRegistry) {
    this.sessionRegistry = sessionRegistry;
  }

  public void expireAllSessions(Long memberId) {
    expireOtherSessions(memberId, null);
  }

  public void expireOtherSessions(Long memberId, String keptSessionId) {
    sessionRegistry.getAllPrincipals().stream()
        .filter(p -> p instanceof LoginMember member && member.id().equals(memberId))
        .flatMap(p -> sessionRegistry.getAllSessions(p, false).stream())
        .filter(s -> !s.getSessionId().equals(keptSessionId))
        .forEach(SessionInformation::expireNow);
  }
}
