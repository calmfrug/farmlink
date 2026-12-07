package com.farmlink.common.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;

class RequestIdFilterOrderTest {

  @Test
  @DisplayName("RequestIdFilter의 필터 순서는 가장 높은 우선순위다")
  void highestPrecedence() {
    assertThat(new RequestIdFilter().getOrder()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
  }
}
