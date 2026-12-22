package com.farmlink.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@TestConfiguration(proxyBeanMethods = false)
public class FastPasswordEncoderConfig {

  private static final int LOWEST_COST = 4;

  @Bean
  @Primary
  PasswordEncoder fastPasswordEncoder() {
    return new BCryptPasswordEncoder(LOWEST_COST);
  }
}
