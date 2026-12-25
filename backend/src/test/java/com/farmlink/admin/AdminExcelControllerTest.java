package com.farmlink.admin;

import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.admin.controller.AdminExcelController;
import com.farmlink.admin.service.ExcelExportService;
import com.farmlink.common.exception.GlobalExceptionHandler;
import com.farmlink.common.exception.PayloadTooLargeMessage;
import com.farmlink.common.security.LoginMember;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

class AdminExcelControllerTest {

  private final ExcelExportService service = mock(ExcelExportService.class);
  private final MockMvc mockMvc =
      MockMvcBuilders.standaloneSetup(
              new AdminExcelController(
                  service,
                  Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"))))
          .setControllerAdvice(new GlobalExceptionHandler(mock(PayloadTooLargeMessage.class)))
          .setCustomArgumentResolvers(new LoginMemberResolver())
          .build();

  @BeforeEach
  void setUp() throws Exception {
    org.mockito.Mockito.doAnswer(
            invocation -> {
              OutputStream out = invocation.getArgument(2);
              out.write(new byte[] {'P', 'K'});
              throw new IllegalStateException("기록 저장 실패");
            })
        .when(service)
        .exportMembers(any(), eq(1L), any(OutputStream.class));
    org.mockito.Mockito.doAnswer(
            invocation -> {
              OutputStream out = invocation.getArgument(3);
              out.write(new byte[] {'P', 'K'});
              throw new IllegalStateException("기록 저장 실패");
            })
        .when(service)
        .exportSettlements(any(), any(), eq(1L), any(OutputStream.class));
  }

  @Test
  @DisplayName("[PRV-03] 기록 저장이 예외로 실패하면 회원 엑셀 응답은 500 오류 JSON이고 xlsx 본문과 Content-Disposition이 없다")
  void membersRecordFailureReturnsErrorJsonWithoutFile() throws Exception {
    mockMvc
        .perform(sameOrigin(get("/api/admin/members/excel")))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(header().doesNotExist("Content-Disposition"))
        .andExpect(content().string(org.hamcrest.Matchers.startsWith("{")));
    ArgumentCaptor<OutputStream> out = ArgumentCaptor.forClass(OutputStream.class);
    verify(service).exportMembers(any(), eq(1L), out.capture());
    assertThat(out.getValue()).isInstanceOf(ByteArrayOutputStream.class);
  }

  @Test
  @DisplayName("[PRV-03] 기록 저장이 예외로 실패하면 정산 엑셀 응답은 500 오류 JSON이고 xlsx 본문과 Content-Disposition이 없다")
  void settlementsRecordFailureReturnsErrorJsonWithoutFile() throws Exception {
    mockMvc
        .perform(
            sameOrigin(get("/api/admin/settlements/excel"))
                .param("from", "2031-04-01")
                .param("to", "2031-04-02"))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(header().doesNotExist("Content-Disposition"))
        .andExpect(content().string(org.hamcrest.Matchers.startsWith("{")));
    ArgumentCaptor<OutputStream> out = ArgumentCaptor.forClass(OutputStream.class);
    verify(service).exportSettlements(any(), any(), eq(1L), out.capture());
    assertThat(out.getValue()).isInstanceOf(ByteArrayOutputStream.class);
  }

  private static final class LoginMemberResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
      return parameter.getParameterType() == LoginMember.class;
    }

    @Override
    public Object resolveArgument(
        MethodParameter parameter,
        ModelAndViewContainer mavContainer,
        NativeWebRequest webRequest,
        WebDataBinderFactory binderFactory) {
      return new LoginMember(1L, "ADMIN", 0, false, false);
    }
  }
}
