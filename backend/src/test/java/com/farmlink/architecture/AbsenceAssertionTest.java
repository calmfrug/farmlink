package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AbsenceAssertionTest {

  private static final String ABSENCE_ONLY =
      """
      mockMvc
          .perform(get("/api/codes/CROP"))
          .andExpect(jsonPath("$[*].code", not(hasItem("MELON"))));
      """;

  private static final String STATUS_AFTER_ABSENCE =
      """
      mockMvc
          .perform(get("/api/members/me"))
          .andExpect(jsonPath("$.password").doesNotExist())
          .andExpect(status().isOk());
      """;

  private static final String STATUS_FIRST =
      """
      mockMvc
          .perform(get("/api/codes/CROP"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$", hasSize(9)))
          .andExpect(jsonPath("$[*].code", not(hasItem("MELON"))));
      """;

  private static final String VALUE_ABSENCE_ONLY =
      """
      class A {
        @Test
        void changesHaveNoPassword() {
          String changes = jdbc.queryForObject("SELECT changes FROM member_history", String.class);
          assertThat(changes).doesNotContain("password");
        }
      }
      """;

  private static final String VALUE_PRESENCE_FIRST =
      """
      class A {
        @Test
        void changesHaveNoPassword() {
          String changes = jdbc.queryForObject("SELECT changes FROM member_history", String.class);
          assertThat(changes).contains("\\"email\\"");
          assertThat(changes).doesNotContain("password");
        }
      }
      """;

  @Test
  @DisplayName("값에 무언가가 없다는 AssertJ 단언 앞에는 같은 테스트의 정상 값 단언이 있다")
  void everyValueAbsenceFollowsPresence() throws IOException {
    List<String> missing;
    try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
      missing =
          files
              .filter(p -> p.toString().endsWith("Test.java"))
              .filter(p -> !p.toString().contains("/architecture/"))
              .flatMap(p ->
                  AbsenceAssertionRule.methodsWithUnguardedValueAbsence(read(p)).stream()
                      .map(name -> p + " " + name))
              .toList();
    }

    assertThat(missing)
        .as("doesNotContain 앞에 그 값이 정상으로 채워졌다는 단언(contains, isEqualTo, hasSize 등)을 둔다")
        .isEmpty();
  }

  @Test
  @DisplayName("정상 값 단언 없이 doesNotContain만 있으면 위반이다")
  void valueAbsenceOnlyIsViolation() {
    assertThat(AbsenceAssertionRule.methodsWithUnguardedValueAbsence(VALUE_ABSENCE_ONLY))
        .containsExactly("changesHaveNoPassword");
  }

  @Test
  @DisplayName("정상 값 단언 뒤의 doesNotContain은 통과한다")
  void valuePresenceFirstPasses() {
    assertThat(AbsenceAssertionRule.methodsWithUnguardedValueAbsence(VALUE_PRESENCE_FIRST))
        .isEmpty();
  }

  @Test
  @DisplayName("응답에 무언가가 없다는 단언 앞에는 같은 요청의 상태 단언이 있다")
  void everyAbsenceAssertionFollowsStatus() throws IOException {
    List<String> missing;
    try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
      missing =
          files
              .filter(p -> p.toString().endsWith("Test.java"))
              .filter(p -> !p.toString().contains("/architecture/"))
              .flatMap(AbsenceAssertionTest::missingIn)
              .toList();
    }

    assertThat(missing)
        .as("부재 단언(not(hasItem), doesNotExist 등) 앞에 .andExpect(status()...)와 정상 본문 단언을 둔다")
        .isEmpty();
  }

  @Test
  @DisplayName("상태 단언 없이 부재만 단언하면 위반이다")
  void absenceOnlyIsViolation() {
    assertThat(AbsenceAssertionRule.statementsMissingStatus(ABSENCE_ONLY)).hasSize(1);
  }

  @Test
  @DisplayName("상태 단언이 부재 단언 뒤에 있으면 위반이다")
  void statusAfterAbsenceIsViolation() {
    assertThat(AbsenceAssertionRule.statementsMissingStatus(STATUS_AFTER_ABSENCE)).hasSize(1);
  }

  @Test
  @DisplayName("상태 단언 뒤의 부재 단언은 통과한다")
  void statusFirstPasses() {
    assertThat(AbsenceAssertionRule.statementsMissingStatus(STATUS_FIRST)).isEmpty();
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static Stream<String> missingIn(Path file) {
    return AbsenceAssertionRule.statementsMissingStatus(read(file)).stream()
        .map(statement -> file + " " + statement);
  }
}
