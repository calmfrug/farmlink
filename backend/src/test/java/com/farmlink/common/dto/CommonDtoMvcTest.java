package com.farmlink.common.dto;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.ProbeSecurityConfig;
import jakarta.validation.Valid;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Import({CommonDtoMvcTest.Probe.class, ProbeSecurityConfig.class})
class CommonDtoMvcTest extends IntegrationTestBase {

  static final String LIST = "/__test-only__/dto/list";
  static final String REASON = "/__test-only__/dto/reason";
  static final String PATCH = "/__test-only__/dto/patch";

  @Autowired MockMvc mockMvc;

  @TestComponent
  @RestController
  static class Probe {
    record PatchDto(PatchField<String> phone) {}

    @GetMapping(LIST)
    PageRequest list(@Valid PageRequest page) {
      return page;
    }

    @PostMapping(REASON)
    String reason(@Valid @RequestBody ReasonRequest request) {
      return request.reason();
    }

    @PostMapping(PATCH)
    String patch(@RequestBody PatchDto dto) {
      return dto.phone().state().name();
    }
  }

  @Test
  @DisplayName("page, size가 없으면 page 0, size 20이다")
  void defaults() throws Exception {
    mockMvc
        .perform(get(LIST))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(20));
  }

  @ParameterizedTest
  @ValueSource(strings = {"1", "100"})
  @DisplayName("size 경계값 1과 100은 통과한다")
  void sizeBoundaryOk(String size) throws Exception {
    mockMvc.perform(get(LIST).param("size", size)).andExpect(status().isOk());
  }

  @ParameterizedTest
  @ValueSource(strings = {"101", "0", "-1"})
  @DisplayName("size 101, 0, -1은 400 INVALID_INPUT이고 field는 size다")
  void sizeOutOfRange(String size) throws Exception {
    mockMvc
        .perform(get(LIST).param("size", size))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("size"));
  }

  @Test
  @DisplayName("page -1은 400 INVALID_INPUT이고 field는 page다")
  void pageNegative() throws Exception {
    mockMvc
        .perform(get(LIST).param("page", "-1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("page"));
  }

  @Test
  @DisplayName("page=abc는 400 INVALID_INPUT이고 field는 page다")
  void pageNotNumber() throws Exception {
    mockMvc
        .perform(get(LIST).param("page", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("page"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"reason\":\"a\"}", "{\"reason\":\"%s\"}"})
  @DisplayName("reason이 없거나 1자이거나 501자이면 400 INVALID_INPUT이고 field는 reason이다")
  void reasonInvalid(String body) throws Exception {
    String json = body.replace("%s", "a".repeat(501));

    mockMvc
        .perform(post(REASON).contentType(MediaType.APPLICATION_JSON).content(json))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"));
  }

  @ParameterizedTest
  @ValueSource(ints = {2, 500})
  @DisplayName("reason 2자와 500자는 통과한다")
  void reasonBoundaryOk(int length) throws Exception {
    mockMvc
        .perform(
            post(REASON)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + "a".repeat(length) + "\"}"))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("PatchField 필드는 springdoc 문서에 감싼 타입 string, null으로 나온다")
  void patchFieldInDocs() throws Exception {
    mockMvc
        .perform(
            get("/v3/api-docs")
                .with(
                    org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.user("admin")
                        .roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.components.schemas.PatchDto.properties.phone.type")
                .value(org.hamcrest.Matchers.contains("string", "null")));
  }

  @Test
  @DisplayName("springdoc 문서는 page, size를 쿼리 파라미터로 보인다")
  void pageParamsInDocs() throws Exception {
    mockMvc
        .perform(
            get("/v3/api-docs")
                .with(
                    org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.user("admin")
                        .roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.paths['/__test-only__/dto/list'].get.parameters[?(@.name=='page')].in")
                .value("query"))
        .andExpect(
            jsonPath("$.paths['/__test-only__/dto/list'].get.parameters[?(@.name=='size')].in")
                .value("query"));
  }
}
