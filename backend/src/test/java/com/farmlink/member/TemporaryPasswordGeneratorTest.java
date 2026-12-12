package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.member.domain.TemporaryPasswordGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TemporaryPasswordGeneratorTest {

  @Test
  @DisplayName("[MEM-11] 생성기를 1,000번 호출하면 모두 12자이고 영문 소문자와 숫자만 쓰며 각각 1자 이상 있다")
  void generatesTwelveLowercaseAndDigits() {
    for (int i = 0; i < 1_000; i++) {
      String password = TemporaryPasswordGenerator.generate();

      assertThat(password).hasSize(12).matches("[a-z0-9]+").matches(".*[a-z].*").matches(".*\\d.*");
    }
  }
}
