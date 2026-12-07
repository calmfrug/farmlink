package com.farmlink.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

class PayloadTooLargeAdviceFormatTest {

  @Test
  @DisplayName("MB로 나누어떨어지는 크기는 MB로 표시한다")
  void formatsWholeMegabytes() {
    assertThat(PayloadTooLargeAdvice.formatSize(DataSize.ofMegabytes(5))).isEqualTo("5MB");
  }

  @Test
  @DisplayName("MB로 나누어떨어지지 않는 크기는 KB로 버림 없이 표시한다")
  void formatsKilobytes() {
    assertThat(PayloadTooLargeAdvice.formatSize(DataSize.ofKilobytes(512))).isEqualTo("512KB");
    assertThat(PayloadTooLargeAdvice.formatSize(DataSize.ofKilobytes(1536))).isEqualTo("1536KB");
  }

  @Test
  @DisplayName("KB로도 나누어떨어지지 않는 크기는 바이트로 표시한다")
  void formatsBytes() {
    assertThat(PayloadTooLargeAdvice.formatSize(DataSize.ofBytes(1500))).isEqualTo("1500B");
  }

  @Test
  @DisplayName("음수(-1, 무제한)는 제한 없음으로 표시한다")
  void formatsUnlimited() {
    assertThat(PayloadTooLargeAdvice.formatSize(DataSize.ofBytes(-1))).isEqualTo("제한 없음");
  }

  @Test
  @DisplayName("0은 0B로 표시한다")
  void formatsZero() {
    assertThat(PayloadTooLargeAdvice.formatSize(DataSize.ofBytes(0))).isEqualTo("0B");
  }

  @Test
  @DisplayName("MultipartProperties 빈이 없으면 숫자 없는 일반 문구로 413을 답한다")
  void usesGenericMessageWithoutMultipartProperties() {
    PayloadTooLargeAdvice advice =
        new PayloadTooLargeAdvice(
            new StaticListableBeanFactory()
                .getBeanProvider(
                    org.springframework.boot.servlet.autoconfigure.MultipartProperties.class));

    var response = advice.handle(new MaxUploadSizeExceededException(1));

    assertThat(response.getStatusCode().value()).isEqualTo(413);
    assertThat(response.getBody().code()).isEqualTo("PAYLOAD_TOO_LARGE");
    assertThat(response.getBody().message()).isEqualTo("요청 크기가 한도를 넘었습니다. 크기를 줄여 다시 시도하세요.");
  }
}
