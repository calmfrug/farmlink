package com.farmlink.support;

import com.farmlink.application.service.ApplicationService;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.resilience.retry.MethodRetryEvent;

@TestConfiguration(proxyBeanMethods = false)
public class DeadlockWatchConfig {

  @Bean
  MockMvcBuilderCustomizer deadlockWatchCustomizer() {
    return builder ->
        builder.alwaysDo(result ->
            DeadlockWatch.recordResponse(
                result.getResponse().getStatus(), result.getResponse().getContentAsString()));
  }

  @EventListener
  void recordCancelRetry(MethodRetryEvent event) {
    if (event.getMethod().getDeclaringClass() == ApplicationService.class
        && event.getMethod().getName().equals("cancel")) {
      DeadlockWatch.record(event.getFailure());
    }
  }
}
