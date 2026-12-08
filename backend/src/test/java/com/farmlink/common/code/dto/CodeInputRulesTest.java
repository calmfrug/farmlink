package com.farmlink.common.code.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CodeInputRulesTest {

  @Test
  @DisplayName("CODE_REGEX의 길이 상한은 CODE_MAX에서 만들어진다")
  void regexUsesCodeMax() {
    Pattern pattern = Pattern.compile(CodeInputRules.CODE_REGEX);

    assertThat(pattern.matcher("A".repeat(CodeInputRules.CODE_MAX)).matches()).isTrue();
    assertThat(pattern.matcher("A".repeat(CodeInputRules.CODE_MAX + 1)).matches()).isFalse();
    assertThat(CodeInputRules.CODE_REGEX).contains("{1," + CodeInputRules.CODE_MAX + "}");
  }
}
