package com.farmlink.common.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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
    PageResponse<String> r = PageResponse.of(List.of("a"), new PageRequest(2, 20), 41);

    assertThat(r.totalPages()).isEqualTo(3);
    assertThat(r.totalElements()).isEqualTo(41);
    assertThat(r.page()).isEqualTo(2);
    assertThat(r.size()).isEqualTo(20);
  }

  @Test
  @DisplayName("전체 0건이면 content가 비고 totalElements 0, totalPages 0이다")
  void empty() {
    PageResponse<String> r = PageResponse.of(List.of(), new PageRequest(null, null), 0);

    assertThat(r.content()).isEmpty();
    assertThat(r.totalElements()).isZero();
    assertThat(r.totalPages()).isZero();
  }
}
