package com.farmlink.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

class PayloadTooLargeAdviceFormatTest {

  @Test
  @DisplayName("MB로 나누어떨어지는 크기는 MB로 표시한다")
  void formatsWholeMegabytes() {
    assertThat(PayloadTooLargeAdvice.formatSize(DataSize.ofMegabytes(5))).isEqualTo("5MB");
  }

  @Test
  @DisplayName("MB로 나누어떨어지지 않는 크기는 KB로 버림 없이 표시한다")
  void formatsKilobytes() {
    assertThat(PayloadTooLargeAdvice.formatSize(DataSize.ofKilobytes(512))).isEqualTo("512KB");
    assertThat(PayloadTooLargeAdvice.formatSize(DataSize.ofKilobytes(1536))).isEqualTo("1536KB");
  }
}
