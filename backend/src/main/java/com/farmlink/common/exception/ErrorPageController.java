package com.farmlink.common.exception;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@Hidden
@RestController
public class ErrorPageController implements ErrorController {

  private static final Logger log = LoggerFactory.getLogger(ErrorPageController.class);

  private final PayloadTooLargeMessage tooLarge;

  public ErrorPageController(PayloadTooLargeMessage tooLarge) {
    this.tooLarge = tooLarge;
  }

  @RequestMapping("/error")
  ResponseEntity<ErrorResponse> error(HttpServletRequest request) {
    Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
    int statusCode = status instanceof Integer i ? i : 500;
    Object cause = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
    ErrorCode code =
        switch (statusCode) {
          case 400 -> ErrorCode.INVALID_INPUT;
          case 413 -> ErrorCode.PAYLOAD_TOO_LARGE;
          default ->
              statusCode == 500
                      && cause instanceof Throwable t
                      && TransientConnectionFailure.matches(t)
                  ? ErrorCode.SERVICE_UNAVAILABLE
                  : ErrorCode.INTERNAL_ERROR;
        };
    String type = cause instanceof Throwable t ? t.getClass().getName() : "-";
    if (code == ErrorCode.INTERNAL_ERROR || code == ErrorCode.SERVICE_UNAVAILABLE) {
      log.error("ERROR 디스패치 status={} type={}", status, type);
    } else {
      log.warn("ERROR 디스패치 status={} type={}", status, type);
    }
    return ResponseEntity.status(code.status())
        .contentType(MediaType.APPLICATION_JSON)
        .body(
            code == ErrorCode.PAYLOAD_TOO_LARGE && isMultipartSizeLimit(cause)
                ? tooLarge.response()
                : ErrorResponse.of(code));
  }

  private static boolean isMultipartSizeLimit(Object cause) {
    for (Throwable t = cause instanceof Throwable e ? e : null; t != null; t = t.getCause()) {
      if (t instanceof MaxUploadSizeExceededException) return true;
    }
    return false;
  }
}
