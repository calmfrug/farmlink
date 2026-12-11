package com.farmlink.batch.config;

import com.farmlink.common.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.listener.SkipListener;

class AutoAttendanceSkipListener implements SkipListener<Long, Long> {

  private static final Logger log = LoggerFactory.getLogger(AutoAttendanceSkipListener.class);

  @Override
  public void onSkipInWrite(Long applicationId, Throwable error) {
    Object code =
        error instanceof BusinessException e ? e.errorCode() : error.getClass().getSimpleName();
    log.warn("자동 출근을 건너뜁니다. applicationId={}, code={}", applicationId, code);
  }
}
