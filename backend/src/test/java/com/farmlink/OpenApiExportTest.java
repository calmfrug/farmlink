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
  @DisplayName("같은 입력이면 두 번 내보낸 파일의 바이트가 같고 servers는 / 하나다")
  void exportIsDeterministic() throws Exception {
    export();
    byte[] first = Files.readAllBytes(TARGET);
    export();
    byte[] second = Files.readAllBytes(TARGET);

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
  }

  private void export() throws Exception {
    String body =
        mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
    @SuppressWarnings("unchecked")
    Map<String, Object> doc = MAPPER.readValue(body, Map.class);
    doc.put("servers", java.util.List.of(Map.of("url", "/")));
    String out = MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(doc) + "\n";
    Files.createDirectories(TARGET.getParent());
    Files.writeString(TARGET, out, StandardCharsets.UTF_8);
  }
}
