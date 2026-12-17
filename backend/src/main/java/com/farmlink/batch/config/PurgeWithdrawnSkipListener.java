package com.farmlink.batch.config;

import com.farmlink.common.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.listener.SkipListener;

class PurgeWithdrawnSkipListener implements SkipListener<Long, Long> {

  private static final Logger log = LoggerFactory.getLogger(PurgeWithdrawnSkipListener.class);

  @Override
  public void onSkipInWrite(Long memberId, Throwable error) {
    Object code =
        error instanceof BusinessException e ? e.errorCode() : error.getClass().getSimpleName();
    log.warn("탈퇴 회원 파기를 건너뜁니다. memberId={}, code={}", memberId, code);
  }
}
