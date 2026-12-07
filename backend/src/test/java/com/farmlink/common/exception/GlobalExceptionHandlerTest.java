package com.farmlink.common.exception;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Import(GlobalExceptionHandlerTest.Probe.class)
class GlobalExceptionHandlerTest extends IntegrationTestBase {

  @Autowired MockMvc mockMvc;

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
        .andExpect(jsonPath("$.fieldErrors[0].field").value("itemId"));
  }

  @Test
  @DisplayName("숫자 쿼리 파라미터에 문자가 오면 400 INVALID_INPUT이고 field는 파라미터 이름이다")
  void queryTypeMismatch() throws Exception {
    mockMvc
        .perform(get("/__probe__/query").param("count", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("count"));
  }

  @Test
  @DisplayName("필수 쿼리 파라미터가 없으면 400 INVALID_INPUT이고 field는 파라미터 이름이다")
  void missingQuery() throws Exception {
    mockMvc
        .perform(get("/__probe__/query"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("count"));
  }

  @Test
  @DisplayName("없는 /api/ 경로는 404 NOT_FOUND JSON이다")
  void unknownApiPath() throws Exception {
    mockMvc
        .perform(get("/api/__nothing__"))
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
  }

  @Test
  @DisplayName("CannotAcquireLockException은 409 CONFLICT_RETRY다")
  void lockTimeout() throws Exception {
    mockMvc
        .perform(get("/__probe__/lock-timeout"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT_RETRY"));
  }

  @TestComponent
  @RestController
  static class Probe {
    record Body(@NotBlank String name, @Size(max = 3) String memo) {}

    @GetMapping("/__probe__/not-found")
    void notFound() {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }

    @GetMapping("/__probe__/invalid-state")
    void invalidState() {
      throw new BusinessException(ErrorCode.INVALID_STATE);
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
