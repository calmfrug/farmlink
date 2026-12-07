package com.farmlink.common.exception;

import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** 예외를 { code, message, fieldErrors } 응답으로 바꾼다. 응답과 로그에 내부 정보를 넣지 않는다. */
@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  @ExceptionHandler(BusinessException.class)
  ResponseEntity<ErrorResponse> business(BusinessException e) {
    ErrorCode code = e.errorCode();
    return ResponseEntity.status(code.status())
        .body(new ErrorResponse(code.name(), e.getMessage(), e.fieldErrors()));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<ErrorResponse> invalid(MethodArgumentNotValidException e) {
    List<FieldError> fields =
        e.getBindingResult().getFieldErrors().stream()
            .map(f -> new FieldError(f.getField(), f.getDefaultMessage()))
            .toList();
    return of(ErrorCode.INVALID_INPUT, fields);
  }

  @ExceptionHandler(HandlerMethodValidationException.class)
  ResponseEntity<ErrorResponse> methodValidation(HandlerMethodValidationException e) {
    List<FieldError> fields =
        e.getParameterValidationResults().stream()
            .flatMap(r ->
                r.getResolvableErrors().stream()
                    .map(err ->
                        new FieldError(
                            String.valueOf(r.getMethodParameter().getParameterName()),
                            err.getDefaultMessage())))
            .toList();
    return of(ErrorCode.INVALID_INPUT, fields);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<ErrorResponse> unreadable(HttpMessageNotReadableException e) {
    return of(ErrorCode.INVALID_INPUT, List.of());
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  ResponseEntity<ErrorResponse> typeMismatch(MethodArgumentTypeMismatchException e) {
    return of(ErrorCode.INVALID_INPUT, List.of(new FieldError(e.getName(), "형식이 올바르지 않습니다.")));
  }

  @ExceptionHandler(MissingServletRequestParameterException.class)
  ResponseEntity<ErrorResponse> missingParam(MissingServletRequestParameterException e) {
    return of(ErrorCode.INVALID_INPUT, List.of(new FieldError(e.getParameterName(), "필수 값입니다.")));
  }

  @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
  ResponseEntity<ErrorResponse> noHandler(Exception e) {
    return of(ErrorCode.NOT_FOUND, List.of());
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  ResponseEntity<ErrorResponse> methodNotAllowed(HttpRequestMethodNotSupportedException e) {
    Set<HttpMethod> allowed = e.getSupportedHttpMethods();
    ResponseEntity.BodyBuilder builder =
        ResponseEntity.status(ErrorCode.METHOD_NOT_ALLOWED.status());
    if (allowed != null && !allowed.isEmpty()) {
      HttpHeaders headers = new HttpHeaders();
      headers.setAllow(allowed);
      builder.headers(headers);
    }
    return builder.body(ErrorResponse.of(ErrorCode.METHOD_NOT_ALLOWED));
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  ResponseEntity<ErrorResponse> unsupportedMediaType(HttpMediaTypeNotSupportedException e) {
    return of(ErrorCode.UNSUPPORTED_MEDIA_TYPE, List.of());
  }

  @ExceptionHandler({DeadlockLoserDataAccessException.class, CannotAcquireLockException.class})
  ResponseEntity<ErrorResponse> conflictRetry(Exception e) {
    log.warn("교착 또는 잠금 대기 초과 type={}", e.getClass().getSimpleName());
    return of(ErrorCode.CONFLICT_RETRY, List.of());
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ErrorResponse> unhandled(Exception e) {
    // 스택 트레이스·예외 메시지(SQL, 경로, 개인정보가 섞일 수 있음)는 남기지 않고 종류만 남긴다.
    log.error("처리하지 못한 예외 type={}", e.getClass().getName());
    return of(ErrorCode.INTERNAL_ERROR, List.of());
  }

  private static ResponseEntity<ErrorResponse> of(ErrorCode code, List<FieldError> fields) {
    return ResponseEntity.status(code.status()).body(ErrorResponse.of(code, fields));
  }
}
