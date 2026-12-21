package com.farmlink.common.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.List;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PageRequestUnitTest {

  @Test
  @DisplayName("page 2, size 20이면 offset은 40이다")
  void offset() {
    assertThat(new PageRequest(2, 20).offset()).isEqualTo(40);
  }

  @Test
  @DisplayName("전체 41건과 size 20이면 totalPages 3, totalElements 41이고 page·size는 요청 값이다")
  void totalPages() {
    PageResponse<String> r =
        PageResponse.of(Collections.nCopies(20, "a"), new PageRequest(1, 20), () -> 41L);

    assertThat(r.totalPages()).isEqualTo(3);
    assertThat(r.totalElements()).isEqualTo(41);
    assertThat(r.page()).isEqualTo(1);
    assertThat(r.size()).isEqualTo(20);
  }

  @Test
  @DisplayName("첫 쪽이 덜 차면 건수 쿼리를 부르지 않고 행 수가 전체 건수다")
  void firstPageNotFullUsesRowCount() {
    PageResponse<String> r =
        PageResponse.of(List.of("a", "b"), new PageRequest(0, 20), mustNotCount());

    assertThat(r.totalElements()).isEqualTo(2);
    assertThat(r.totalPages()).isEqualTo(1);
  }

  @Test
  @DisplayName("뒤쪽 쪽이 덜 차면 건수 쿼리를 부르지 않고 offset + 행 수가 전체 건수다")
  void laterPageNotFullUsesOffsetAndRowCount() {
    PageResponse<String> r = PageResponse.of(List.of("a"), new PageRequest(2, 20), mustNotCount());

    assertThat(r.totalElements()).isEqualTo(41);
    assertThat(r.totalPages()).isEqualTo(3);
  }

  @Test
  @DisplayName("첫 쪽이 0건이면 건수 쿼리를 부르지 않고 전체 0건이다")
  void firstPageEmptyDoesNotCount() {
    PageResponse<String> r =
        PageResponse.of(List.of(), new PageRequest(null, null), mustNotCount());

    assertThat(r.content()).isEmpty();
    assertThat(r.totalElements()).isZero();
    assertThat(r.totalPages()).isZero();
  }

  @Test
  @DisplayName("뒤쪽 쪽이 0건이면 건수 쿼리를 불러 그 값을 쓴다")
  void laterPageEmptyCounts() {
    PageResponse<String> r = PageResponse.of(List.of(), new PageRequest(2, 20), () -> 41L);

    assertThat(r.totalElements()).isEqualTo(41);
    assertThat(r.totalPages()).isEqualTo(3);
  }

  @Test
  @DisplayName("한 쪽이 가득 차면 건수 쿼리를 불러 그 값을 쓴다")
  void fullPageCounts() {
    PageResponse<String> r = PageResponse.of(List.of("a", "b"), new PageRequest(0, 2), () -> 5L);

    assertThat(r.totalElements()).isEqualTo(5);
    assertThat(r.totalPages()).isEqualTo(3);
  }

  private static LongSupplier mustNotCount() {
    return () -> {
      throw new AssertionError("건수 쿼리를 부르면 안 된다");
    };
  }
}
