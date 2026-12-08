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

class BeanOverrideTest {

  private static final String SPY_FIELD =
      "class A {\n  @Mockito" + "SpyBean PasswordEncoder encoder;\n}\n";

  @Test
  @DisplayName("빈 교체는 SpyBeansIntegrationTestBase에만 둔다")
  void overridesOnlyInSharedBase() throws IOException {
    List<Path> violations;
    try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
      violations =
          files
              .filter(p -> p.toString().endsWith(".java"))
              .filter(p -> BeanOverrideRule.violates(p, read(p)))
              .toList();
    }

    assertThat(violations)
        .as(
            "빈 교체는 컨텍스트와 Hikari 풀을 하나 더 만든다. support/SpyBeansIntegrationTestBase에 필드를 더하고 그 클래스를 상속하세요")
        .isEmpty();
  }

  @Test
  @DisplayName("공용 베이스 밖의 빈 교체 필드는 위반이다")
  void overrideOutsideBaseIsViolation() {
    assertThat(BeanOverrideRule.violates(Path.of("src/test/java/A.java"), SPY_FIELD)).isTrue();
  }

  @Test
  @DisplayName("패키지를 붙인 빈 교체 어노테이션도 위반이다")
  void qualifiedOverrideIsViolation() {
    String source =
        "class A {\n  @org.springframework.test.context.bean.override.mockito.Mockito"
            + "Bean Clock clock;\n}\n";

    assertThat(BeanOverrideRule.violates(Path.of("src/test/java/A.java"), source)).isTrue();
  }

  @Test
  @DisplayName("공용 베이스의 빈 교체 필드는 위반이 아니다")
  void overrideInBasePasses() {
    assertThat(BeanOverrideRule.violates(BeanOverrideRule.SHARED_BASE, SPY_FIELD)).isFalse();
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
