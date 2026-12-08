package com.farmlink.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@TestConfiguration(proxyBeanMethods = false)
public class ProbeSecurityConfig {

  @Bean
  @Order(0)
  SecurityFilterChain probeSecurityFilterChain(HttpSecurity http) throws Exception {
    http.securityMatcher("/__probe__/**", "/__rid__/**", "/__test-only__/**")
        .authorizeHttpRequests(a -> a.anyRequest().permitAll())
        .csrf(csrf -> csrf.disable());
    return http.build();
  }
}
