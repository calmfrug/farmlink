package com.farmlink.common.file;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DataSizeFormatterTest {

  @ParameterizedTest
  @CsvSource({
    "5242880, 5MB",
    "10485760, 10MB",
    "1536, 1536바이트",
    "5243904, 5121KB",
    "1000, 1000바이트",
    "0, 0바이트",
    "-1, 무제한"
  })
  @DisplayName("MB로 나누어떨어지면 MB, KB로만이면 KB, 아니면 바이트, 0은 0바이트, -1은 무제한이다")
  void format(long bytes, String expected) {
    assertThat(DataSizeFormatter.format(bytes)).isEqualTo(expected);
  }
}
