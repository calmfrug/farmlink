package com.farmlink.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordEncoderCostTest extends IntegrationTestBase {

  @Autowired
  @Qualifier("passwordEncoder")
  private PasswordEncoder productionEncoder;

  @Test
  @DisplayName("[MEM-01] 운영 비밀번호 인코더는 비용 10의 BCrypt 해시를 만든다")
  void productionEncoderUsesBCryptCostTen() {
    assertThat(productionEncoder.encode("farm1234")).startsWith("$2a$10$");
  }
}
