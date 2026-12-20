package com.farmlink.batch.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RowLimitedChunksTest {

  private record Target(long id, int rows) {}

  @Test
  @DisplayName("[BAT-01] 행 수 합이 상한과 정확히 같으면 한 묶음이다")
  void exactLimitStaysInOneChunk() {
    List<Target> targets = List.of(new Target(1L, 200), new Target(2L, 200));

    assertThat(RowLimitedChunks.split(targets, Target::rows, 400))
        .containsExactly(List.of(new Target(1L, 200), new Target(2L, 200)));
  }

  @Test
  @DisplayName("[BAT-01] 행 수 합이 상한을 1 넘으면 두 묶음으로 나눈다")
  void oneOverLimitSplitsIntoTwoChunks() {
    List<Target> targets = List.of(new Target(1L, 200), new Target(2L, 201));

    assertThat(RowLimitedChunks.split(targets, Target::rows, 400))
        .containsExactly(List.of(new Target(1L, 200)), List.of(new Target(2L, 201)));
  }

  @Test
  @DisplayName("[BAT-01] 혼자 상한을 넘는 공고는 단독 묶음이고 앞뒤 공고와 섞이지 않는다")
  void oversizedTargetIsAlone() {
    List<Target> targets = List.of(new Target(1L, 10), new Target(2L, 500), new Target(3L, 10));

    assertThat(RowLimitedChunks.split(targets, Target::rows, 400))
        .containsExactly(
            List.of(new Target(1L, 10)), List.of(new Target(2L, 500)), List.of(new Target(3L, 10)));
  }

  @Test
  @DisplayName("[BAT-01] 빈 목록이면 묶음은 0개다")
  void emptyTargetsProduceNoChunks() {
    assertThat(RowLimitedChunks.split(List.<Target>of(), Target::rows, 400)).isEmpty();
  }

  @Test
  @DisplayName("[BAT-01] 묶음은 입력 id 순서를 지킨다")
  void preservesInputOrder() {
    List<Target> targets =
        List.of(
            new Target(1L, 100),
            new Target(2L, 100),
            new Target(3L, 100),
            new Target(4L, 100),
            new Target(5L, 100));

    assertThat(RowLimitedChunks.split(targets, Target::rows, 200))
        .containsExactly(
            List.of(new Target(1L, 100), new Target(2L, 100)),
            List.of(new Target(3L, 100), new Target(4L, 100)),
            List.of(new Target(5L, 100)));
  }
}
