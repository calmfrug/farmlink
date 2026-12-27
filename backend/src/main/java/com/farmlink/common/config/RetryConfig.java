package com.farmlink.common.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.resilience.retry.MethodRetryEvent;

@Configuration(proxyBeanMethods = false)
@EnableResilientMethods
class RetryConfig {

  private static final Logger log = LoggerFactory.getLogger(RetryConfig.class);

  @EventListener
  void logDeadlock(MethodRetryEvent event) {
    if (event.getFailure() instanceof DeadlockLoserDataAccessException) {
      log.warn("교착으로 롤백했습니다. method={}", event.getMethod().getName());
    }
  }
}
