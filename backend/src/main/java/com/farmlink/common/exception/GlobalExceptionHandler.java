package com.farmlink.common.exception;

import com.farmlink.common.file.DataSizeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.catalina.connector.ClientAbortException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.core.MethodParameter;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** 예외를 { code, message, fieldErrors } 응답으로 바꾼다. 응답과 로그에 내부 정보를 넣지 않는다. */
@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  private final MultipartProperties multipart;

  public GlobalExceptionHandler(MultipartProperties multipart) {
    this.multipart = multipart;
  }

  @ExceptionHandler(BusinessException.class)
  ResponseEntity<ErrorResponse> business(BusinessException e) {
    ErrorCode code = e.errorCode();
    return json(code, new ErrorResponse(code.name(), e.getMessage(), e.fieldErrors()));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<ErrorResponse> invalid(MethodArgumentNotValidException e) {
    return of(ErrorCode.INVALID_INPUT, toFieldErrors(e.getBindingResult().getFieldErrors()));
  }

  @ExceptionHandler(HandlerMethodValidationException.class)
  ResponseEntity<ErrorResponse> methodValidation(HandlerMethodValidationException e) {
    List<FieldError> fields = new ArrayList<>();
    for (ParameterValidationResult r : e.getParameterValidationResults()) {
      if (r instanceof ParameterErrors pe) {
        fields.addAll(toFieldErrors(pe.getFieldErrors()));
      } else {
        String name = parameterName(r.getMethodParameter());
        r.getResolvableErrors()
            .forEach(err -> fields.add(new FieldError(name, err.getDefaultMessage())));
      }
    }
    return of(ErrorCode.INVALID_INPUT, fields);
  }

  /**
   * 바인딩 실패는 Spring 변환 문구와 입력값을 내보내지 않고 고정 문구를 쓴다. 한 field는 한 번만 담고, 필수 계열 제약을 우선하며 그 밖에는 처음 것을 쓴다.
   * field는 처음 나온 순서로 둔다.
   */
  private static List<FieldError> toFieldErrors(
      List<org.springframework.validation.FieldError> errors) {
    Map<String, org.springframework.validation.FieldError> chosen = new LinkedHashMap<>();
    for (org.springframework.validation.FieldError f : errors) {
      org.springframework.validation.FieldError prev = chosen.get(f.getField());
      if (prev == null || (!isRequired(prev) && isRequired(f))) {
        chosen.merge(f.getField(), f, (old, cur) -> cur);
      }
    }
    return chosen.values().stream()
        .map(f ->
            new FieldError(
                f.getField(), f.isBindingFailure() ? TYPE_MISMATCH : f.getDefaultMessage()))
        .toList();
  }

  private static boolean isRequired(org.springframework.validation.FieldError f) {
    String code = f.getCode();
    return "NotBlank".equals(code) || "NotNull".equals(code) || "NotEmpty".equals(code);
  }

  private static String parameterName(MethodParameter p) {
    RequestParam rp = p.getParameterAnnotation(RequestParam.class);
    if (rp != null && !rp.name().isEmpty()) return rp.name();
    PathVariable pv = p.getParameterAnnotation(PathVariable.class);
    if (pv != null && !pv.name().isEmpty()) return pv.name();
    RequestHeader rh = p.getParameterAnnotation(RequestHeader.class);
    if (rh != null && !rh.name().isEmpty()) return rh.name();
    return String.valueOf(p.getParameterName());
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<ErrorResponse> unreadable(HttpMessageNotReadableException e) {
    return of(ErrorCode.INVALID_INPUT, List.of());
  }

  @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
  ResponseEntity<ErrorResponse> notAcceptable(HttpMediaTypeNotAcceptableException e) {
    return of(ErrorCode.INVALID_INPUT, List.of());
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  ResponseEntity<ErrorResponse> typeMismatch(MethodArgumentTypeMismatchException e) {
    return of(ErrorCode.INVALID_INPUT, List.of(new FieldError(e.getName(), TYPE_MISMATCH)));
  }

  @ExceptionHandler(MissingServletRequestParameterException.class)
  ResponseEntity<ErrorResponse> missingParam(MissingServletRequestParameterException e) {
    return of(ErrorCode.INVALID_INPUT, List.of(new FieldError(e.getParameterName(), REQUIRED)));
  }

  @ExceptionHandler(MissingRequestHeaderException.class)
  ResponseEntity<ErrorResponse> missingHeader(MissingRequestHeaderException e) {
    return of(ErrorCode.INVALID_INPUT, List.of(new FieldError(e.getHeaderName(), REQUIRED)));
  }

  @ExceptionHandler(MissingServletRequestPartException.class)
  ResponseEntity<ErrorResponse> missingPart(MissingServletRequestPartException e) {
    return of(ErrorCode.INVALID_INPUT, List.of(new FieldError(e.getRequestPartName(), REQUIRED)));
  }

  /** 깨진 multipart 본문은 400이다. 파일당·요청 전체 크기 초과는 413이고 메시지의 숫자는 multipart 설정에서 만든다. */
  @ExceptionHandler(MultipartException.class)
  ResponseEntity<ErrorResponse> multipart(MultipartException e) {
    if (e instanceof MaxUploadSizeExceededException) {
      ErrorCode code = ErrorCode.PAYLOAD_TOO_LARGE;
      String message = tooLargeMessage();
      return json(code, new ErrorResponse(code.name(), message, List.of()));
    }
    return of(ErrorCode.INVALID_INPUT, List.of());
  }

  /** 무제한(-1)인 한도의 절은 뺀다. */
  private String tooLargeMessage() {
    long file = multipart.getMaxFileSize().toBytes();
    long request = multipart.getMaxRequestSize().toBytes();
    List<String> clauses = new ArrayList<>();
    if (file >= 0) clauses.add("파일은 " + DataSizeFormatter.format(file) + " 이하");
    if (request >= 0) clauses.add("요청 전체는 " + DataSizeFormatter.format(request) + " 이하");
    if (clauses.isEmpty()) return "요청이 너무 큽니다.";
    return "요청이 너무 큽니다. " + String.join(", ", clauses) + "여야 합니다.";
  }

  /** 그 밖의 바인딩 오류(쿠키 누락 등)는 field 없이 400이다. */
  @ExceptionHandler(ServletRequestBindingException.class)
  ResponseEntity<ErrorResponse> binding(ServletRequestBindingException e) {
    return of(ErrorCode.INVALID_INPUT, List.of());
  }

  /** 경로 변수 매핑 누락은 서버 설정 오류다. */
  @ExceptionHandler(MissingPathVariableException.class)
  ResponseEntity<ErrorResponse> missingPathVariable(MissingPathVariableException e) {
    return unhandled(e);
  }

  @ExceptionHandler({AsyncRequestNotUsableException.class, ClientAbortException.class})
  void clientGone(Exception e) {
    // 연결이 끊겨 응답을 쓸 수 없다. 응답도 ERROR 로그도 남기지 않는다.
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
    return builder
        .contentType(MediaType.APPLICATION_JSON)
        .body(ErrorResponse.of(ErrorCode.METHOD_NOT_ALLOWED));
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  ResponseEntity<ErrorResponse> unsupportedMediaType(HttpMediaTypeNotSupportedException e) {
    return of(ErrorCode.UNSUPPORTED_MEDIA_TYPE, List.of());
  }

  @ExceptionHandler(PessimisticLockingFailureException.class)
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
    return json(code, ErrorResponse.of(code, fields));
  }

  /** 오류 응답은 Accept와 상관없이 JSON이다. */
  private static ResponseEntity<ErrorResponse> json(ErrorCode code, ErrorResponse body) {
    return ResponseEntity.status(code.status()).contentType(MediaType.APPLICATION_JSON).body(body);
  }
}
