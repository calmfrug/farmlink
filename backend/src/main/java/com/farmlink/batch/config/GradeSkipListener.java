package com.farmlink.batch.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.listener.SkipListener;

class GradeSkipListener implements SkipListener<Long, Long> {

  private static final Logger log = LoggerFactory.getLogger(GradeSkipListener.class);

  @Override
  public void onSkipInWrite(Long memberId, Throwable error) {
    log.warn("등급 산정을 건너뜁니다. memberId={}, code={}", memberId, error.getClass().getSimpleName());
  }
}
