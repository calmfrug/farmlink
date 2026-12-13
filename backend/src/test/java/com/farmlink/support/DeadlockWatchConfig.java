package com.farmlink.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
public class DeadlockWatchConfig {

  @Bean
  MockMvcBuilderCustomizer deadlockWatchCustomizer() {
    return builder ->
        builder.alwaysDo(result ->
            DeadlockWatch.recordResponse(
                result.getResponse().getStatus(), result.getResponse().getContentAsString()));
  }
}
