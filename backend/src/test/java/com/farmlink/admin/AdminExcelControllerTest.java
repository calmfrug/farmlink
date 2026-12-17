package com.farmlink.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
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
import java.io.OutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AdminExcelControllerTest {

  private final ExcelExportService service = mock(ExcelExportService.class);
  private final MockMvc mockMvc =
      MockMvcBuilders.standaloneSetup(
              new AdminExcelController(
                  service,
                  Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"))))
          .setControllerAdvice(new GlobalExceptionHandler(mock(PayloadTooLargeMessage.class)))
          .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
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
  }

  @Test
  @DisplayName("[PRV-03] 기록 저장이 예외로 실패하면 회원 엑셀 응답은 500 오류 JSON이고 xlsx 본문과 Content-Disposition이 없다")
  void membersRecordFailureReturnsErrorJsonWithoutFile() throws Exception {
    UsernamePasswordAuthenticationToken auth =
        new UsernamePasswordAuthenticationToken(new LoginMember(1L, "ADMIN"), null, List.of());

    mockMvc
        .perform(get("/api/admin/members/excel").with(authentication(auth)))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentType(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(header().doesNotExist("Content-Disposition"))
        .andExpect(content().string(org.hamcrest.Matchers.startsWith("{")));
  }
}
