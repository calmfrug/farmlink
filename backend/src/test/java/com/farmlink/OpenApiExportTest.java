package com.farmlink;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.farmlink.support.IntegrationTestBase;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** ADR-022: /v3/api-docs를 frontend/src/api/openapi.json으로 내보낸다. 결과는 커밋한다. */
class OpenApiExportTest extends IntegrationTestBase {

  private static final Path TARGET = Path.of("..", "frontend", "src", "api", "openapi.json");

  private static final JsonMapper MAPPER =
      JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("키 순서만 다른 같은 JSON은 같은 바이트로 직렬화되고 servers는 / 하나다")
  void serializationIsOrderIndependent() throws Exception {
    // 같은 입력 JSON의 정렬·직렬화가 같은 바이트를 내는지만 본다.
    // JVM 간 결정성(springdoc 출력 자체)은 CI의 openapi.json diff 검사가 맡는다.
    String a = "{\"b\":1,\"a\":{\"y\":[1,2],\"x\":2},\"servers\":[{\"url\":\"http://x\"}]}";
    String b = "{\"servers\":[{\"url\":\"http://y\"}],\"a\":{\"x\":2,\"y\":[1,2]},\"b\":1}";

    byte[] first = render(a).getBytes(StandardCharsets.UTF_8);
    byte[] second = render(b).getBytes(StandardCharsets.UTF_8);

    assertThat(second).isEqualTo(first);
    Map<?, ?> doc = MAPPER.readValue(first, Map.class);
    assertThat(doc.get("servers")).isEqualTo(java.util.List.of(Map.of("url", "/")));
  }

  @Test
  @DisplayName("다른 테스트 클래스의 중첩 TestComponent 컨트롤러 경로는 openapi.json에 없다")
  void testOnlyControllerIsNotExported() throws Exception {
    export();
    String json = Files.readString(TARGET, StandardCharsets.UTF_8);

    assertThat(json).contains("\"openapi\"");
    assertThat(json).doesNotContain(TestOnlyControllerHostTest.PATH);
    assertThat(json).doesNotContain("/__test-only__");
  }

  private static String render(String json) throws Exception {
    @SuppressWarnings("unchecked")
    Map<String, Object> doc = MAPPER.readValue(json, Map.class);
    doc.put("servers", java.util.List.of(Map.of("url", "/")));
    return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(doc) + "\n";
  }

  private void export() throws Exception {
    var response =
        mockMvc
            .perform(
                get("/v3/api-docs")
                    .with(
                        org.springframework.security.test.web.servlet.request
                            .SecurityMockMvcRequestPostProcessors.user("admin")
                            .roles("ADMIN")))
            .andReturn()
            .getResponse();
    assertThat(response.getStatus()).isEqualTo(200);
    String body = response.getContentAsString();
    assertThat(body).contains("\"openapi\"");
    String out = render(body);
    Files.createDirectories(TARGET.getParent());
    Files.writeString(TARGET, out, StandardCharsets.UTF_8);
  }
}
