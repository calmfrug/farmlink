package com.farmlink.common.code.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CodeInputRulesTest {

  @Test
  @DisplayName("CODE_REGEX는 CODE_MAX 길이까지 받고 그보다 길면 거부한다")
  void regexUsesCodeMax() {
    Pattern pattern = Pattern.compile(CodeInputRules.CODE_REGEX);

    assertThat(pattern.matcher("A".repeat(CodeInputRules.CODE_MAX)).matches()).isTrue();
    assertThat(pattern.matcher("A".repeat(CodeInputRules.CODE_MAX + 1)).matches()).isFalse();
  }
}
