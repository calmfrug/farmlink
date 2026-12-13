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

  private static final String REQUIRED = "필수 항목이에요. 값을 입력하거나 골라 주세요.";
  private static final String MISMATCH = "형식이 맞지 않아요. 값을 확인해 주세요.";
  private static final String PAGE_MESSAGE = "페이지 번호는 0 이상으로 입력해 주세요.";
  private static final String SIZE_MESSAGE = "페이지 크기는 1~100 사이로 입력해 주세요.";
  private static final String REASON_MESSAGE = "사유는 2~500자로 입력해 주세요.";
  static final String LIST = "/__test-only__/dto/list";
  static final String REASON = "/__test-only__/dto/reason";
  static final String PATCH = "/__test-only__/dto/patch";

  @Autowired MockMvc mockMvc;

  @TestComponent
  @RestController
  static class Probe {
    record PatchDto(PatchField<String> phone) {}

    enum Grade {
      A,
      B
    }

    record EnumHolder(PatchField<Grade> grade) {}

    @PostMapping("/__test-only__/dto/enum")
    EnumHolder enumHolder(@RequestBody EnumHolder holder) {
      return holder;
    }

    record SharedInner(String name) {}

    record SharedHolder(PatchField<SharedInner> optional, SharedInner plain) {}

    @PostMapping("/__test-only__/dto/shared")
    SharedHolder shared(@RequestBody SharedHolder holder) {
      return holder;
    }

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
        .andExpect(jsonPath("$.fieldErrors[0].field").value("size"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(SIZE_MESSAGE));
  }

  @Test
  @DisplayName("page -1은 400 INVALID_INPUT이고 field는 page다")
  void pageNegative() throws Exception {
    mockMvc
        .perform(get(LIST).param("page", "-1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("page"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(PAGE_MESSAGE));
  }

  @Test
  @DisplayName("page=abc는 400 INVALID_INPUT이고 field는 page다")
  void pageNotNumber() throws Exception {
    mockMvc
        .perform(get(LIST).param("page", "abc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("page"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(MISMATCH));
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
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(
            jsonPath("$.fieldErrors[0].message")
                .value(body.equals("{}") ? REQUIRED : REASON_MESSAGE));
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
  @DisplayName("PatchField<객체> 필드만 null을 허용하고 공유 컴포넌트 스키마는 바뀌지 않는다")
  void sharedSchemaUnchanged() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs").with(admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.components.schemas.SharedInner.type").value("object"))
        .andExpect(
            jsonPath("$.components.schemas.SharedHolder.properties.plain.$ref")
                .value("#/components/schemas/SharedInner"))
        .andExpect(
            jsonPath("$.components.schemas.SharedHolder.properties.optional.anyOf[0].$ref")
                .value("#/components/schemas/SharedInner"))
        .andExpect(
            jsonPath("$.components.schemas.SharedHolder.properties.optional.anyOf[1].type")
                .value("null"));
  }

  @Test
  @DisplayName("reason이 공백 두 자이면 400이고 메시지는 필수 입력 문구다")
  void reasonBlank() throws Exception {
    mockMvc
        .perform(
            post(REASON).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"  \"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("필수 항목이에요. 값을 입력하거나 골라 주세요."));
  }

  @Test
  @DisplayName("reason 길이 위반 메시지는 SCREENS 문구다")
  void reasonLengthMessage() throws Exception {
    mockMvc
        .perform(post(REASON).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"a\"}"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("사유는 2~500자로 입력해 주세요."));
  }

  @Test
  @DisplayName("size 범위 위반 메시지는 SCREENS 문구다")
  void sizeMessage() throws Exception {
    mockMvc
        .perform(get(LIST).param("size", "101"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("페이지 크기는 1~100 사이로 입력해 주세요."));
  }

  @Test
  @DisplayName("page 범위 위반 메시지는 SCREENS 문구다")
  void pageMessage() throws Exception {
    mockMvc
        .perform(get(LIST).param("page", "-1"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("페이지 번호는 0 이상으로 입력해 주세요."));
  }

  @Test
  @DisplayName("빈 값 page=, size=는 기본값이다")
  void emptyValuesUseDefaults() throws Exception {
    mockMvc
        .perform(get(LIST).param("page", "").param("size", ""))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(20));
  }

  private static org.springframework.test.web.servlet.request.RequestPostProcessor admin() {
    return org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.user("admin")
        .roles("ADMIN");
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

  @ParameterizedTest
  @ValueSource(strings = {"", " "})
  @DisplayName("reason이 빈 문자열이나 공백이면 fieldErrors에 reason이 하나뿐이고 필수 문구다")
  void reasonBlankSingleError(String reason) throws Exception {
    mockMvc
        .perform(
            post(REASON)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + reason + "\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("필수 항목이에요. 값을 입력하거나 골라 주세요."));
  }

  @Test
  @DisplayName("PatchField<enum> 필드의 문서 스키마는 type과 enum 모두에 null을 포함한다")
  void patchFieldEnumNullable() throws Exception {
    mockMvc
        .perform(get("/v3/api-docs").with(admin()))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.components.schemas.EnumHolder.properties.grade.type")
                .value(org.hamcrest.Matchers.hasItems("string", "null")))
        .andExpect(
            jsonPath("$.components.schemas.EnumHolder.properties.grade.enum")
                .value(org.hamcrest.Matchers.hasItems("A", "B", null)));
  }
}
