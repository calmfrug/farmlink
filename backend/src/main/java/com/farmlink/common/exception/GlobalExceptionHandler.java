package com.farmlink.common.exception;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.catalina.connector.ClientAbortException;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import tools.jackson.databind.exc.InvalidFormatException;

@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  private final PayloadTooLargeMessage tooLarge;

  public GlobalExceptionHandler(PayloadTooLargeMessage tooLarge) {
    this.tooLarge = tooLarge;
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
        String prefix = pe.getContainerIndex() == null ? "" : "[" + pe.getContainerIndex() + "].";
        toFieldErrors(pe.getFieldErrors())
            .forEach(f -> fields.add(new FieldError(prefix + f.field(), f.message())));
      } else {
        String name = parameterName(r.getMethodParameter());
        r.getResolvableErrors()
            .forEach(err -> fields.add(new FieldError(name, err.getDefaultMessage())));
      }
    }
    return of(ErrorCode.INVALID_INPUT, fields);
  }

  private static List<FieldError> toFieldErrors(
      List<org.springframework.validation.FieldError> errors) {
    Map<String, org.springframework.validation.FieldError> chosen = new LinkedHashMap<>();
    for (org.springframework.validation.FieldError f : errors) {
      org.springframework.validation.FieldError prev = chosen.get(f.getField());
      if (prev == null || (!isRequired(prev) && isRequired(f))) {
        chosen.put(f.getField(), f);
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
    return "NotBlank".equals(code)
        || "NotNull".equals(code)
        || "NotEmpty".equals(code)
        || "NotBlankIfPresent".equals(code);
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
    if (e.getCause() instanceof InvalidFormatException format
        && format.getTargetType() == LocalDate.class
        && !format.getPath().isEmpty()) {
      String field = format.getPath().get(0).getPropertyName();
      return of(ErrorCode.INVALID_INPUT, List.of(new FieldError(field, TYPE_MISMATCH)));
    }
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

  @ExceptionHandler(MultipartException.class)
  ResponseEntity<ErrorResponse> multipart(MultipartException e) {
    if (e instanceof MaxUploadSizeExceededException) {
      return json(ErrorCode.PAYLOAD_TOO_LARGE, tooLarge.response());
    }
    return of(ErrorCode.INVALID_INPUT, List.of());
  }

  @ExceptionHandler(ServletRequestBindingException.class)
  ResponseEntity<ErrorResponse> binding(ServletRequestBindingException e) {
    return of(ErrorCode.INVALID_INPUT, List.of());
  }

  @ExceptionHandler(InvalidParameterException.class)
  ResponseEntity<ErrorResponse> malformedParameter(InvalidParameterException e) {
    return of(ErrorCode.INVALID_INPUT, List.of());
  }

  @ExceptionHandler(MissingPathVariableException.class)
  ResponseEntity<ErrorResponse> missingPathVariable(MissingPathVariableException e) {
    return unhandled(e);
  }

  @ExceptionHandler({AsyncRequestNotUsableException.class, ClientAbortException.class})
  void clientGone(Exception e) {}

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
    if (TransientConnectionFailure.matches(e)) {
      log.error("DB 커넥션을 얻지 못했습니다. type={}", e.getClass().getName());
      return of(ErrorCode.SERVICE_UNAVAILABLE, List.of());
    }
    log.error("처리하지 못한 예외 {}", StackTraceText.withoutMessages(e));
    return of(ErrorCode.INTERNAL_ERROR, List.of());
  }

  private static ResponseEntity<ErrorResponse> of(ErrorCode code, List<FieldError> fields) {
    return json(code, ErrorResponse.of(code, fields));
  }

  private static ResponseEntity<ErrorResponse> json(ErrorCode code, ErrorResponse body) {
    return ResponseEntity.status(code.status()).contentType(MediaType.APPLICATION_JSON).body(body);
  }
}
