package com.farmlink.common.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.common.logging.RequestIdFilter;
import com.farmlink.support.IntegrationTestBase;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import java.sql.SQLTransientConnectionException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@ExtendWith(OutputCaptureExtension.class)
class ErrorDispatchTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired GlobalExceptionHandler handler;

  private static MockHttpServletRequestBuilder errorDispatch(int statusCode) {
    return get("/error")
        .with(r -> {
          r.setDispatcherType(DispatcherType.ERROR);
          return r;
        })
        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, statusCode);
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 413과 Accept text/html도 413 PAYLOAD_TOO_LARGE JSON이다")
  void status413HtmlAccept() throws Exception {
    mockMvc
        .perform(errorDispatch(413).header("Accept", "text/html"))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
  }

  @Test
  @DisplayName("ERROR 디스패치로 다시 들어온 요청의 /error 처리 로그에 원 요청 ID가 있다")
  void requestIdInErrorDispatchLog(CapturedOutput output) throws Exception {
    mockMvc
        .perform(errorDispatch(400).requestAttr(RequestIdFilter.ATTRIBUTE, "rid-err-1"))
        .andExpect(status().isBadRequest());
    assertThat(output.getOut()).containsPattern("\\[rid-err-1\\] .*ERROR 디스패치");
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 500은 원인 예외 클래스 이름과 함께 ERROR 레벨로 남긴다")
  void status500LoggedAsError(CapturedOutput output) throws Exception {
    mockMvc
        .perform(
            errorDispatch(500)
                .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("x")))
        .andExpect(status().isInternalServerError());
    assertThat(output.getOut())
        .containsPattern("ERROR .*ERROR 디스패치 status=500 type=java.lang.IllegalStateException");
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 400은 WARN 레벨로 남긴다")
  void status400LoggedAsWarn(CapturedOutput output) throws Exception {
    mockMvc.perform(errorDispatch(400)).andExpect(status().isBadRequest());
    assertThat(output.getOut()).containsPattern("WARN .*ERROR 디스패치 status=400 type=-");
  }

  @Test
  @DisplayName(
      "ERROR 디스패치 상태 500의 원인 사슬에 SQLTransientConnectionException이 있으면 503 SERVICE_UNAVAILABLE이고 ERROR 레벨로 남긴다")
  void status500TransientConnection(CapturedOutput output) throws Exception {
    Exception cause =
        new RuntimeException("wrap", new SQLTransientConnectionException("connection timeout"));

    mockMvc
        .perform(errorDispatch(500).requestAttr(RequestDispatcher.ERROR_EXCEPTION, cause))
        .andExpect(status().isServiceUnavailable())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
        .andExpect(jsonPath("$.message").value(ErrorCode.SERVICE_UNAVAILABLE.message()))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));

    assertThat(output.getOut())
        .containsPattern("ERROR .*ERROR 디스패치 status=500 type=java.lang.RuntimeException");
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 500의 원인이 SQLTransientConnectionException이 아니면 500 INTERNAL_ERROR다")
  void status500OtherCauseIs500() throws Exception {
    mockMvc
        .perform(
            errorDispatch(500)
                .requestAttr(
                    RequestDispatcher.ERROR_EXCEPTION,
                    new RuntimeException("wrap", new IllegalStateException("x"))))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  private void expect(int statusCode, int expected, String code) throws Exception {
    mockMvc
        .perform(errorDispatch(statusCode))
        .andExpect(status().is(expected))
        .andExpect(jsonPath("$.code").value(code))
        .andExpect(jsonPath("$.fieldErrors", hasSize(0)));
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 400은 400 INVALID_INPUT JSON이다")
  void status400() throws Exception {
    expect(400, 400, "INVALID_INPUT");
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 413은 413 PAYLOAD_TOO_LARGE JSON이다")
  void status413() throws Exception {
    expect(413, 413, "PAYLOAD_TOO_LARGE");
  }

  @Test
  @DisplayName("ERROR 디스패치 413의 multipart 크기 초과 원인은 MVC 413 응답과 같은 message다")
  void status413MessageSameAsMvc() throws Exception {
    var mvc = handler.multipart(new MaxUploadSizeExceededException(1L));
    assertThat(mvc.getStatusCode().value()).isEqualTo(413);
    assertThat(mvc.getBody().message()).contains("MB");

    mockMvc
        .perform(
            errorDispatch(413)
                .requestAttr(
                    RequestDispatcher.ERROR_EXCEPTION, new MaxUploadSizeExceededException(1L)))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.message").value(mvc.getBody().message()));
  }

  @Test
  @DisplayName("ERROR 디스패치 413의 원인이 multipart가 아니면 multipart 한도 문구 없이 기본 413 문구다")
  void status413NonMultipartCauseUsesDefaultMessage() throws Exception {
    mockMvc
        .perform(
            errorDispatch(413)
                .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("x")))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.message").value(ErrorCode.PAYLOAD_TOO_LARGE.message()));
  }

  @Test
  @DisplayName("ERROR 디스패치 413의 원인이 없으면 기본 413 문구다")
  void status413WithoutCauseUsesDefaultMessage() throws Exception {
    mockMvc
        .perform(errorDispatch(413))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.message").value(ErrorCode.PAYLOAD_TOO_LARGE.message()));
  }

  @Test
  @DisplayName("ERROR 디스패치 상태 500과 그 밖의 상태는 500 INTERNAL_ERROR JSON이다")
  void otherStatuses() throws Exception {
    expect(500, 500, "INTERNAL_ERROR");
    expect(502, 500, "INTERNAL_ERROR");
    expect(404, 500, "INTERNAL_ERROR");
  }
}
