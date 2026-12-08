package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InvalidInputAssertionTest {

  private static final String FIELD_ONLY =
      """
      class A {
        @Test
        void invalid() throws Exception {
          perform()
              .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
              .andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
        }
      }
      """;

  private static final String FIELD_AND_MESSAGE =
      """
      class A {
        @Test
        void invalid() throws Exception {
          perform()
              .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
              .andExpect(jsonPath("$.fieldErrors[0].field").value("name"))
              .andExpect(jsonPath("$.fieldErrors[0].message").value(NAME_MESSAGE));
        }
      }
      """;

  @Test
  @DisplayName("400 INVALID_INPUT 테스트는 fieldErrors의 field와 message를 함께 단언한다")
  void everyTestAssertsMessage() throws IOException {
    List<String> missing;
    try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
      missing =
          files
              .filter(p -> p.toString().endsWith("Test.java"))
              .flatMap(InvalidInputAssertionTest::missingIn)
              .toList();
    }

    assertThat(missing).as("fieldErrors[].message를 SCREENS 5절 입력 검증 문구로 단언하세요").isEmpty();
  }

  @Test
  @DisplayName("field만 단언한 INVALID_INPUT 테스트는 위반이다")
  void fieldOnlyIsViolation() {
    assertThat(InvalidInputAssertionRule.methodsMissingMessage(FIELD_ONLY))
        .containsExactly("invalid");
  }

  @Test
  @DisplayName("field와 message를 함께 단언하면 통과한다")
  void fieldAndMessagePasses() {
    assertThat(InvalidInputAssertionRule.methodsMissingMessage(FIELD_AND_MESSAGE)).isEmpty();
  }

  private static Stream<String> missingIn(Path file) {
    try {
      return InvalidInputAssertionRule.methodsMissingMessage(Files.readString(file)).stream()
          .map(name -> file + " " + name);
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }
}
