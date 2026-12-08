package com.farmlink.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * S04 이전 테스트의 프로브 컨트롤러(/__probe__, /__rid__, /__test-only__)는 /api 밖이라 운영 규칙에서는 denyAll이다. 이 경로만 보안
 * 없이 통과시켜 그 테스트들이 보안과 무관하게 자기 대상만 검증하게 한다. 운영 체인의 규칙은 바꾸지 않는다.
 */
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
