package com.farmlink.common.sql;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LockedRowsTest {

  @Test
  @DisplayName("[BAT-01] LockedRows.requireAll은 바뀐 행 수가 넘긴 id 수와 같으면 예외를 던지지 않는다")
  void sameCountPasses() {
    assertThatCode(() -> LockedRows.requireAll(List.of(1L, 2L), 2)).doesNotThrowAnyException();
    assertThatCode(() -> LockedRows.requireAll(List.of(), 0)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName(
      "[BAT-01] LockedRows.requireAll은 바뀐 행 수가 넘긴 id 수와 다르면 기대 수와 바뀐 수를 담은 IllegalStateException을 던진다")
  void mismatchThrowsWithCounts() {
    assertThatThrownBy(() -> LockedRows.requireAll(List.of(1L, 2L), 1))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("2")
        .hasMessageContaining("1");
  }

  @Test
  @DisplayName("[BAT-01] LockedRows.requireOne은 바뀐 행이 하나가 아니면 바뀐 수를 담은 IllegalStateException을 던진다")
  void requireOneThrowsUnlessOneRow() {
    assertThatCode(() -> LockedRows.requireOne(1)).doesNotThrowAnyException();
    assertThatThrownBy(() -> LockedRows.requireOne(0))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("0개");
  }
}
