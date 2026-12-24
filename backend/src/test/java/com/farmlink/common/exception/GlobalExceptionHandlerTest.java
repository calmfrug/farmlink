package com.farmlink.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.DeadlockWatch;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.ProbeSecurityConfig;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.sql.SQLTransientConnectionException;
import java.util.List;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MultipartFile;

@Import({GlobalExceptionHandlerTest.Probe.class, ProbeSecurityConfig.class})
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("교착 응답은 MockMvc를 지나며 DeadlockWatch에 기록되어 failIfAny가 실패한다")
  void deadlockResponseIsWatched() throws Exception {
    mockMvc.perform(get("/__probe__/deadlock")).andExpect(status().isConflict());

    assertThatThrownBy(DeadlockWatch::failIfAny).isInstanceOf(AssertionError.class);
  }

  @Test
  @DisplayName("문구 없는 BusinessException(NOT_FOUND)의 message는 표의 기본 message다")
  void defaultMessage() throws Exception {
    mockMvc
        .perform(get("/__probe__/not-found"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").value("대상을 찾을 수 없습니다."));
  }

  @Test
  @DisplayName("BusinessException(INVALID_STATE)는 409와 공통 오류 본문이다")
  void invalidState() throws Exception {
    mockMvc
        .perform(get("/__probe__/invalid-state"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value("현재 상태에서는 처리할 수 없습니다."))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("BusinessException(TOO_MANY_UPLOADS)는 429 TOO_MANY_UPLOADS이고 Retry-After 헤더가 없다")
  void tooManyUploads() throws Exception {
    mockMvc
        .perform(get("/__probe__/too-many-uploads"))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().doesNotExist("Retry-After"))
        .andExpect(jsonPath("$.code").value("TOO_MANY_UPLOADS"))
        .andExpect(jsonPath("$.message").value("이미 처리 중인 사진 업로드가 있습니다. 끝난 뒤 다시 올리세요."))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("field가 있는 BusinessException(DUPLICATE)는 409 DUPLICATE와 fieldErrors다")
  void duplicateWithField() throws Exception {
    mockMvc
        .perform(get("/__probe__/duplicate"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("email"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("이미 가입된 이메일입니다."));
  }

  @Test
  @DisplayName("@Valid 요청 DTO의 두 필드가 틀리면 400 INVALID_INPUT이고 fieldErrors에 둘 다 있다")
  void validationTwoFields() throws Exception {
    mockMvc
        .perform(
            post("/__probe__/valid")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"\",\"memo\":\"toolong\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(2)))
        .andExpect(jsonPath("$.fieldErrors[?(@.field=='name')]").exists())
        .andExpect(jsonPath("$.fieldErrors[?(@.field=='memo')]").exists());
  }

  @Test
  @DisplayName("깨진 JSON은 400 INVALID_INPUT이고 fieldErrors가 빈 배열이다")
  void brokenJson() throws Exception {
    mockMvc
        .perform(post("/__probe__/valid").contentType(MediaType.APPLICATION_JSON).content("{bad"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("숫자 경로 변수에 문자가 오면 400 INVALID_INPUT이고 field는 경로 변수 이름이다")
  void pathVariableTypeMismatch() throws Exception {
    mockMvc
        .perform(get("/__probe__/items/abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("itemId"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISMATCH));
  }

  @Test
  @DisplayName("숫자 쿼리 파라미터에 문자가 오면 400 INVALID_INPUT이고 field는 파라미터 이름이다")
  void queryTypeMismatch() throws Exception {
    mockMvc
        .perform(get("/__probe__/query").param("count", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("count"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISMATCH));
  }

  @Test
  @DisplayName("필수 쿼리 파라미터가 없으면 400 INVALID_INPUT이고 field는 파라미터 이름이다")
  void missingQuery() throws Exception {
    mockMvc
        .perform(get("/__probe__/query"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("count"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISSING));
  }

  @Test
  @DisplayName("없는 /api/ 경로는 404 NOT_FOUND JSON이다")
  void unknownApiPath() throws Exception {
    mockMvc
        .perform(get("/api/__nothing__").with(user("u").roles("USER")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("GET만 있는 경로를 DELETE로 부르면 405 METHOD_NOT_ALLOWED이고 Allow 헤더가 있다")
  void methodNotAllowed() throws Exception {
    mockMvc
        .perform(delete("/__probe__/not-found"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
        .andExpect(header().string("Allow", containsString("GET")));
  }

  @Test
  @DisplayName("JSON만 받는 경로에 text/plain 본문을 보내면 415 UNSUPPORTED_MEDIA_TYPE이다")
  void unsupportedMediaType() throws Exception {
    mockMvc
        .perform(post("/__probe__/valid").contentType(MediaType.TEXT_PLAIN).content("x"))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
  }

  @Test
  @DisplayName("처리하지 못한 예외는 500 INTERNAL_ERROR이고 message에 내부 정보가 없다")
  void unhandled() throws Exception {
    mockMvc
        .perform(get("/__probe__/boom"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").value("일시적인 오류입니다. 잠시 후 다시 시도하세요."))
        .andExpect(content().string(not(containsString("IllegalStateException"))))
        .andExpect(content().string(not(containsString("secret-detail"))));
  }

  @Test
  @DisplayName("DeadlockLoserDataAccessException은 409 CONFLICT_RETRY와 표 문구다")
  void deadlock() throws Exception {
    mockMvc
        .perform(get("/__probe__/deadlock"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT_RETRY"))
        .andExpect(jsonPath("$.message").value("잠시 후 다시 시도하세요."));
    DeadlockWatch.clear();
  }

  @Test
  @DisplayName("CannotAcquireLockException은 409 CONFLICT_RETRY다")
  void lockTimeout() throws Exception {
    mockMvc
        .perform(get("/__probe__/lock-timeout"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT_RETRY"));
    DeadlockWatch.clear();
  }

  private static final String MISSING = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String MEMO_MESSAGE = "메모는 3자 이하로 입력하세요.";
  private static final String MIN_MESSAGE = "페이지 크기는 1 이상으로 입력하세요.";
  private static final String MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";

  @Test
  @DisplayName("필수 요청 헤더가 없으면 400 INVALID_INPUT이고 field는 헤더 이름이다")
  void missingHeader() throws Exception {
    mockMvc
        .perform(get("/__probe__/header"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("X-Probe"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISSING));
  }

  @Test
  @DisplayName("메서드 파라미터 제약을 어기면 400 INVALID_INPUT이고 field는 요청 파라미터 이름이다")
  void methodParamConstraint() throws Exception {
    mockMvc
        .perform(get("/__probe__/min").param("page_size", "0"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("page_size"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MIN_MESSAGE));
  }

  @Test
  @DisplayName("JSON만 내는 경로에 Accept text/csv면 400 INVALID_INPUT이다")
  void notAcceptable() throws Exception {
    mockMvc
        .perform(get("/__probe__/json-only").header("Accept", "text/csv"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("타입 불일치와 필수 누락의 fieldErrors message는 문서 문구다")
  void fieldMessages() throws Exception {
    mockMvc
        .perform(get("/__probe__/query").param("count", "abc"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISMATCH));
    mockMvc
        .perform(get("/__probe__/query"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISSING));
  }

  @Test
  @DisplayName("@ModelAttribute 숫자 필드에 문자가 오면 타입 불일치 문구이고 변환 문구와 입력값이 없다")
  void modelAttributeMismatch() throws Exception {
    mockMvc
        .perform(get("/__probe__/model").param("page", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("page"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISMATCH))
        .andExpect(content().string(not(containsString("abc"))))
        .andExpect(content().string(not(containsString("convert"))));
  }

  @Test
  @DisplayName("@Valid @RequestBody와 제약 있는 @RequestParam을 함께 받을 때 본문 필드 오류의 field는 본문 필드 이름이다")
  void bodyFieldWithParamConstraint() throws Exception {
    mockMvc
        .perform(
            post("/__probe__/body-and-param")
                .param("size", "5")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors", hasSize(1)))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
  }

  @Test
  @DisplayName("필수 multipart part가 없으면 400 INVALID_INPUT이고 field는 part 이름이다")
  void missingPart() throws Exception {
    mockMvc
        .perform(multipart("/__probe__/part"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("file"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISSING));
  }

  @Test
  @DisplayName("경계가 깨진 multipart 본문은 400 INVALID_INPUT이고 fieldErrors는 빈 배열이다")
  void brokenMultipart() throws Exception {
    mockMvc
        .perform(post("/__probe__/part").contentType("text/plain").content("broken"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName(
      "MultipartException 자체는 400 INVALID_INPUT이고 크기 초과(MaxUploadSizeExceededException)는 413이다")
  void multipartExceptionTypes() throws Exception {
    mockMvc
        .perform(get("/__probe__/multipart-error"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
    mockMvc
        .perform(get("/__probe__/multipart-too-large"))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
  }

  private static String tooLargeMessage(long file, long request) {
    org.springframework.boot.servlet.autoconfigure.MultipartProperties p =
        new org.springframework.boot.servlet.autoconfigure.MultipartProperties();
    p.setMaxFileSize(org.springframework.util.unit.DataSize.ofBytes(file));
    p.setMaxRequestSize(org.springframework.util.unit.DataSize.ofBytes(request));
    var res =
        new GlobalExceptionHandler(new PayloadTooLargeMessage(p))
            .multipart(new org.springframework.web.multipart.MaxUploadSizeExceededException(1));
    assertThat(res.getStatusCode().value()).isEqualTo(413);
    return res.getBody().message();
  }

  @Test
  @DisplayName("413 message의 숫자는 기본값과 다른 설정(파일 1536바이트, 요청 3MB)에서도 설정 값이다")
  void payloadTooLargeMessageFromSettings() {
    assertThat(tooLargeMessage(1536, 3L * 1024 * 1024))
        .isEqualTo("요청이 너무 큽니다. 파일은 1536바이트 이하, 요청 전체는 3MB 이하여야 합니다.");
  }

  @Test
  @DisplayName("413 message는 무제한(-1)인 한도의 절을 뺀다")
  void payloadTooLargeMessageUnlimited() {
    assertThat(tooLargeMessage(-1, 3L * 1024 * 1024)).isEqualTo("요청이 너무 큽니다. 요청 전체는 3MB 이하여야 합니다.");
    assertThat(tooLargeMessage(1536, -1)).isEqualTo("요청이 너무 큽니다. 파일은 1536바이트 이하여야 합니다.");
    assertThat(tooLargeMessage(-1, -1)).isEqualTo("요청이 너무 큽니다.");
  }

  @Test
  @DisplayName("PessimisticLockingFailureException은 409 CONFLICT_RETRY다")
  void pessimisticLocking() throws Exception {
    mockMvc
        .perform(get("/__probe__/pessimistic"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT_RETRY"));
    DeadlockWatch.clear();
  }

  @Test
  @DisplayName("Accept text/html로 없는 /api/ 경로를 부르면 404 NOT_FOUND이고 Content-Type은 JSON이다")
  void notFoundWithHtmlAccept() throws Exception {
    mockMvc
        .perform(
            get("/api/__nothing__").with(user("u").roles("USER")).header("Accept", "text/html"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("경로 변수 매핑 누락 같은 서버 설정 오류는 500 INTERNAL_ERROR다")
  void missingPathVariableIsServerError() throws Exception {
    mockMvc
        .perform(get("/__probe__/broken-path"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
  }

  @Test
  @DisplayName("목록 본문 요소의 검증 오류 field는 [인덱스].필드다")
  void listBodyElementFieldHasIndex() throws Exception {
    mockMvc
        .perform(
            post("/__probe__/list-body")
                .contentType(MediaType.APPLICATION_JSON)
                .content("[{\"name\":\"a\"},{\"name\":\"b\",\"memo\":\"long\"}]"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("[1].memo")))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MEMO_MESSAGE));
  }

  @Test
  @DisplayName("처리하지 못한 예외는 원인 예외까지 종류와 코드 위치를 로그에 남기고 메시지는 남기지 않는다")
  void unhandledLogsLocationWithoutMessage(CapturedOutput output) throws Exception {
    mockMvc
        .perform(get("/__probe__/unhandled"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

    assertThat(output.getAll())
        .contains("처리하지 못한 예외 java.lang.IllegalStateException")
        .contains("Caused by: java.lang.IllegalArgumentException")
        .contains("GlobalExceptionHandlerTest$Probe.unhandled(GlobalExceptionHandlerTest.java:")
        .contains("GlobalExceptionHandlerTest$Probe.parsePhone(GlobalExceptionHandlerTest.java:")
        .doesNotContain("010-1234-5678");
  }

  @Test
  @DisplayName("DB 커넥션을 얻지 못한 예외는 종류만 한 줄로 남긴다")
  void connectionFailureLogsOneLine(CapturedOutput output) throws Exception {
    mockMvc
        .perform(get("/__probe__/no-connection"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

    assertThat(output.getAll())
        .contains("DB 커넥션을 얻지 못했습니다. type=java.lang.IllegalStateException")
        .doesNotContain("GlobalExceptionHandlerTest$Probe.noConnection(");
  }

  @Test
  @DisplayName("AsyncRequestNotUsableException(연결 끊김)은 처리하지 못한 예외 로그를 남기지 않는다")
  void asyncAbortNotLogged(CapturedOutput output) throws Exception {
    MvcResult result = mockMvc.perform(get("/__probe__/abort-async")).andReturn();

    assertThat(result.getResolvedException()).isInstanceOf(AsyncRequestNotUsableException.class);
    assertThat(output.getAll()).doesNotContain("처리하지 못한 예외");
  }

  @Test
  @DisplayName("ClientAbortException(연결 끊김)은 처리하지 못한 예외 로그를 남기지 않는다")
  void ioAbortNotLogged(CapturedOutput output) throws Exception {
    MvcResult result = mockMvc.perform(get("/__probe__/abort-io")).andReturn();

    assertThat(result.getResolvedException()).isInstanceOf(ClientAbortException.class);
    assertThat(output.getAll()).doesNotContain("처리하지 못한 예외");
  }

  @ParameterizedTest
  @ValueSource(strings = {"1.5", "1.0", "1e0"})
  @DisplayName("본문 JSON 정수 필드의 소수 표기는 400 INVALID_INPUT이고 fieldErrors가 빈 배열이다")
  void fractionalIntegerFieldIsRejected(String value) throws Exception {
    mockMvc
        .perform(
            post("/__probe__/int-body")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"count\":" + value + "}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("본문 JSON 정수 필드의 정수 표기는 받는다")
  void integerFieldIsAccepted() throws Exception {
    mockMvc
        .perform(
            post("/__probe__/int-body")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"count\":2}"))
        .andExpect(status().isOk());
  }

  @TestComponent
  @RestController
  static class Probe {
    record IntBody(int count) {}

    @PostMapping("/__probe__/int-body")
    void intBody(@RequestBody IntBody body) {}

    record Body(@NotBlank String name, @Size(max = 3, message = MEMO_MESSAGE) String memo) {}

    public static class Paging {
      private int page;

      public int getPage() {
        return page;
      }

      public void setPage(int page) {
        this.page = page;
      }
    }

    @GetMapping("/__probe__/header")
    void header(@RequestHeader("X-Probe") String h) {}

    @GetMapping("/__probe__/min")
    void min(@RequestParam("page_size") @Min(value = 1, message = MIN_MESSAGE) int pageSize) {}

    @GetMapping(value = "/__probe__/json-only", produces = MediaType.APPLICATION_JSON_VALUE)
    String jsonOnly() {
      return "{}";
    }

    @GetMapping("/__probe__/model")
    void model(Paging paging) {}

    @PostMapping("/__probe__/list-body")
    void listBody(@RequestBody List<@Valid Body> bodies) {}

    @PostMapping("/__probe__/body-and-param")
    void bodyAndParam(@Valid @RequestBody Body body, @RequestParam("size") @Min(1) int size) {}

    @GetMapping("/__probe__/multipart-error")
    void multipartError() {
      throw new org.springframework.web.multipart.MultipartException("broken");
    }

    @GetMapping("/__probe__/multipart-too-large")
    void multipartTooLarge() {
      throw new org.springframework.web.multipart.MaxUploadSizeExceededException(1L);
    }

    @PostMapping("/__probe__/part")
    void part(@RequestPart("file") MultipartFile file) {}

    @GetMapping("/__probe__/pessimistic")
    void pessimistic() {
      throw new PessimisticLockingFailureException("x");
    }

    @GetMapping("/__probe__/broken-path")
    void brokenPath(@PathVariable("nothing") String nothing) {}

    @GetMapping("/__probe__/unhandled")
    void unhandled() {
      try {
        parsePhone("010-1234-5678");
      } catch (IllegalArgumentException e) {
        throw new IllegalStateException("저장 실패 010-1234-5678", e);
      }
    }

    private void parsePhone(String phone) {
      throw new IllegalArgumentException("잘못된 번호 " + phone);
    }

    @GetMapping("/__probe__/no-connection")
    void noConnection() {
      throw new IllegalStateException(new SQLTransientConnectionException("timeout"));
    }

    @GetMapping("/__probe__/abort-async")
    void abortAsync() throws Exception {
      throw new AsyncRequestNotUsableException("gone");
    }

    @GetMapping("/__probe__/abort-io")
    void abortIo() throws Exception {
      throw new ClientAbortException(new IOException("broken pipe"));
    }

    @GetMapping("/__probe__/not-found")
    void notFound() {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }

    @GetMapping("/__probe__/invalid-state")
    void invalidState() {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }

    @GetMapping("/__probe__/too-many-uploads")
    void tooManyUploads() {
      throw new BusinessException(ErrorCode.TOO_MANY_UPLOADS);
    }

    @GetMapping("/__probe__/duplicate")
    void duplicate() {
      throw new BusinessException(
          ErrorCode.DUPLICATE, "이미 처리된 요청입니다.", List.of(new FieldError("email", "이미 가입된 이메일입니다.")));
    }

    @PostMapping(value = "/__probe__/valid", consumes = MediaType.APPLICATION_JSON_VALUE)
    void valid(@Valid @RequestBody Body body) {}

    @GetMapping("/__probe__/items/{itemId}")
    void item(@PathVariable Long itemId) {}

    @GetMapping("/__probe__/query")
    void query(@RequestParam int count) {}

    @GetMapping("/__probe__/boom")
    void boom() {
      throw new IllegalStateException("secret-detail");
    }

    @GetMapping("/__probe__/deadlock")
    void deadlock() {
      throw new DeadlockLoserDataAccessException("deadlock", null);
    }

    @GetMapping("/__probe__/lock-timeout")
    void lockTimeout() {
      throw new CannotAcquireLockException("timeout");
    }
  }
}
