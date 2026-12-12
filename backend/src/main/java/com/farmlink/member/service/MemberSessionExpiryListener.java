package com.farmlink.member.service;

import com.farmlink.common.security.MemberSessionExpirer;
import com.farmlink.member.domain.MemberPasswordResetEvent;
import com.farmlink.member.domain.MemberSuspendedEvent;
import com.farmlink.member.domain.MemberWithdrawnEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class MemberSessionExpiryListener {

  private static final Logger log = LoggerFactory.getLogger(MemberSessionExpiryListener.class);

  private final MemberSessionExpirer expirer;

  public MemberSessionExpiryListener(MemberSessionExpirer expirer) {
    this.expirer = expirer;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onSuspended(MemberSuspendedEvent event) {
    expire(event.memberId());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onWithdrawn(MemberWithdrawnEvent event) {
    expire(event.memberId());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onPasswordReset(MemberPasswordResetEvent event) {
    expire(event.memberId());
  }

  private void expire(Long memberId) {
    try {
      expirer.expireAllSessions(memberId);
    } catch (RuntimeException e) {
      log.error("회원 세션 만료에 실패했다. memberId={}", memberId, e);
    }
  }
}
