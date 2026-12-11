package com.farmlink.batch.config;

import com.farmlink.common.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.listener.SkipListener;

class GradeSkipListener implements SkipListener<Long, Long> {

  private static final Logger log = LoggerFactory.getLogger(GradeSkipListener.class);

  @Override
  public void onSkipInWrite(Long memberId, Throwable error) {
    Object code =
        error instanceof BusinessException e ? e.errorCode() : error.getClass().getSimpleName();
    log.warn("등급 산정을 건너뜁니다. memberId={}, code={}", memberId, code);
  }
}
