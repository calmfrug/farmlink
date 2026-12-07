package com.farmlink.common.web;

import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 업로드 크기 초과(multipart 한도)를 API 공통 오류 형식으로 돌려준다.
 *
 * <p>골격 단계의 임시 처리다. S01에서 공통 예외 체계(ErrorCode, BusinessException)가 생기면 그쪽으로 흡수하고 이 클래스는 지운다. 그래서 이
 * 예외 하나만 다룬다.
 */
@RestControllerAdvice
public class PayloadTooLargeAdvice {

  private static final String GENERIC_MESSAGE = "요청 크기가 한도를 넘었습니다. 크기를 줄여 다시 시도하세요.";

  private final ObjectProvider<MultipartProperties> multipartProperties;

  public PayloadTooLargeAdvice(ObjectProvider<MultipartProperties> multipartProperties) {
    this.multipartProperties = multipartProperties;
  }

  public record ErrorBody(String code, String message, List<FieldError> fieldErrors) {}

  public record FieldError(String field, String message) {}

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<ErrorBody> handle(MaxUploadSizeExceededException e) {
    MultipartProperties props = multipartProperties.getIfAvailable();
    String message =
        props == null
            ? GENERIC_MESSAGE
            : String.format(
                "요청 크기가 한도를 넘었습니다. 한도는 사진 파일당 %s, 요청 전체 %s입니다. 크기를 줄여 다시 시도하세요.",
                formatSize(props.getMaxFileSize()), formatSize(props.getMaxRequestSize()));
    return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE)
        .body(new ErrorBody("PAYLOAD_TOO_LARGE", message, List.of()));
  }

  /** 음수(-1, 무제한)는 "제한 없음", MB로 나누어떨어지면 MB, KB로 나누어떨어지면 KB, 아니면 바이트로 버림 없이 표시한다. */
  static String formatSize(DataSize size) {
    long bytes = size.toBytes();
    if (bytes < 0) {
      return "제한 없음";
    }
    if (bytes == 0) {
      return "0B";
    }
    if (bytes % (1024 * 1024) == 0) {
      return (bytes / (1024 * 1024)) + "MB";
    }
    if (bytes % 1024 == 0) {
      return (bytes / 1024) + "KB";
    }
    return bytes + "B";
  }
}
