package com.farmlink;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.farmlink.support.IntegrationTestBase;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

class OpenApiExportTest extends IntegrationTestBase {

  private static final Path TARGET =
      Path.of(
          Objects.requireNonNull(
              System.getProperty("farmlink.openapi-export"),
              "Gradle test 태스크가 farmlink.openapi-export 시스템 속성을 넘겨야 합니다."));

  private static final JsonMapper MAPPER =
      JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

  @Autowired MockMvc mockMvc;

  @Test
  @DisplayName("키 순서만 다른 같은 JSON은 같은 바이트로 직렬화되고 servers는 / 하나다")
  void serializationIsOrderIndependent() throws Exception {
    String a = "{\"b\":1,\"a\":{\"y\":[1,2],\"x\":2},\"servers\":[{\"url\":\"http://x\"}]}";
    String b = "{\"servers\":[{\"url\":\"http://y\"}],\"a\":{\"x\":2,\"y\":[1,2]},\"b\":1}";

    byte[] first = render(a).getBytes(StandardCharsets.UTF_8);
    byte[] second = render(b).getBytes(StandardCharsets.UTF_8);

    assertThat(second).isEqualTo(first);
    Map<?, ?> doc = MAPPER.readValue(first, Map.class);
    assertThat(doc.get("servers")).isEqualTo(List.of(Map.of("url", "/")));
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

  @Test
  @DisplayName("내 정보 조회·변경·비밀번호 변경 operation에는 인증 주체에서 새어 나온 query 파라미터가 없다")
  void myInfoOperationsHaveNoPrincipalParameters() throws Exception {
    export();
    Map<String, Object> doc =
        MAPPER.readValue(
            Files.readString(TARGET, StandardCharsets.UTF_8), new TypeReference<>() {});
    Map<String, Map<String, Map<String, Object>>> paths = cast(doc.get("paths"));

    assertThat(paths.get("/api/members/me").get("get")).containsKey("responses");
    assertThat(paths.get("/api/members/me").get("patch")).containsKey("requestBody");
    assertThat(paths.get("/api/members/me/password").get("patch")).containsKey("requestBody");
    assertThat(paths.get("/api/members/me").get("get")).doesNotContainKey("parameters");
    assertThat(paths.get("/api/members/me").get("patch")).doesNotContainKey("parameters");
    assertThat(paths.get("/api/members/me/password").get("patch")).doesNotContainKey("parameters");
  }

  @Test
  @DisplayName("공고 수정 요청 스키마의 속성은 공고 등록 요청 필드 집합과 같다")
  void jobUpdateSchemaHasSameFieldsAsCreate() throws Exception {
    export();
    Map<String, Object> doc =
        MAPPER.readValue(
            Files.readString(TARGET, StandardCharsets.UTF_8), new TypeReference<>() {});
    Map<String, Map<String, Map<String, Object>>> components = cast(doc.get("components"));
    Map<String, Map<String, Object>> schemas = cast(components.get("schemas"));
    Map<String, Object> update = cast(schemas.get("JobUpdateRequest").get("properties"));
    Map<String, Object> create = cast(schemas.get("JobCreateRequest").get("properties"));

    assertThat(create).isNotEmpty();
    assertThat(update.keySet()).containsExactlyInAnyOrderElementsOf(create.keySet());
  }

  @Test
  @DisplayName("공고 응답 스키마는 항상 오는 필드를 required로, 비어 있을 수 있는 필드를 null 허용으로 드러낸다")
  void jobResponseSchemasExposeRequiredAndNullable() throws Exception {
    export();
    Map<String, Map<String, Map<String, Object>>> schemas = schemas();

    assertThat(required(schemas, "JobSummary"))
        .contains(
            "id", "title", "status", "firstWorkDate", "lastWorkDate", "dailyWage", "createdAt")
        .doesNotContain(
            "thumbnailFileId", "posterAvgRating", "editable", "deletable", "hiddenReason");
    assertThat(required(schemas, "JobDetail"))
        .contains("id", "status", "firstWorkDate", "lastWorkDate", "poster", "files", "workDates")
        .doesNotContain("myApplication", "hiddenReason", "hasActiveApplications");
    assertThat(required(schemas, "JobFileItem"))
        .containsExactlyInAnyOrder("id", "originalName", "contentType", "sizeBytes");
    assertThat(required(schemas, "JobPosterSummary")).contains("id", "name", "completedCount");
    assertThat(required(schemas, "MyApplicationRef"))
        .containsExactlyInAnyOrder("id", "status", "workDates");

    assertThat(property(schemas, "JobSummary", "thumbnailFileId").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "JobSummary", "id").get("type")).isEqualTo("integer");
  }

  @Test
  @DisplayName("모든 응답 스키마의 필드는 required이거나 null 허용이다")
  void everyResponseFieldIsRequiredOrNullable() throws Exception {
    export();
    Map<String, Object> doc =
        MAPPER.readValue(
            Files.readString(TARGET, StandardCharsets.UTF_8), new TypeReference<>() {});
    Map<String, Map<String, Map<String, Object>>> schemas = schemas();
    Map<String, Map<String, Map<String, Object>>> paths = cast(doc.get("paths"));
    Set<String> responses = new TreeSet<>();
    paths.values().stream()
        .flatMap(operations -> operations.values().stream())
        .forEach(operation -> collectSchemas(operation.get("responses"), schemas, responses));

    List<String> undeclared = new ArrayList<>();
    for (String name : responses) {
      Map<String, Object> properties = cast(((Map<?, ?>) schemas.get(name)).get("properties"));
      if (properties == null) {
        continue;
      }
      List<String> required = required(schemas, name);
      properties.forEach((field, schema) -> {
        if (required.contains(field) == allowsNull(schema)) {
          undeclared.add(name + "." + field);
        }
      });
    }

    assertThat(responses).contains("MemberMe", "PageResponseNotificationItem");
    assertThat(undeclared)
        .as("늘 오는 필드는 @Schema(requiredMode = REQUIRED), 비어 있을 수 있는 필드는 @Schema(nullable = true)")
        .isEmpty();
  }

  private static void collectSchemas(
      Object node, Map<String, Map<String, Map<String, Object>>> schemas, Set<String> found) {
    if (node instanceof Map<?, ?> map) {
      if (map.get("$ref") instanceof String ref) {
        String name = ref.substring(ref.lastIndexOf('/') + 1);
        if (found.add(name)) {
          collectSchemas(schemas.get(name), schemas, found);
        }
      }
      map.values().forEach(value -> collectSchemas(value, schemas, found));
    } else if (node instanceof List<?> list) {
      list.forEach(value -> collectSchemas(value, schemas, found));
    }
  }

  private static boolean allowsNull(Object schema) {
    Map<?, ?> property = (Map<?, ?>) schema;
    if (property.get("type") instanceof List<?> types && types.contains("null")) {
      return true;
    }
    return property.get("oneOf") instanceof List<?> options
        && options.contains(Map.of("type", "null"));
  }

  @Test
  @DisplayName("내 지원 참조의 status는 지원 상태 enum 값으로 제한된다")
  void myApplicationRefStatusIsEnum() throws Exception {
    export();
    Map<String, Map<String, Map<String, Object>>> schemas = schemas();

    assertThat(property(schemas, "MyApplicationRef", "status").get("enum"))
        .isEqualTo(
            java.util.Arrays.stream(com.farmlink.application.domain.ApplicationStatus.values())
                .map(Enum::name)
                .toList());
  }

  @Test
  @DisplayName("신고·차단 응답 스키마는 항상 오는 필드를 required로, 비어 있을 수 있는 필드를 null 허용으로 드러낸다")
  void reportAndBlockResponseSchemasExposeRequiredAndNullable() throws Exception {
    export();
    Map<String, Map<String, Map<String, Object>>> schemas = schemas();

    assertThat(required(schemas, "BlockItem"))
        .contains("id", "memberA", "memberB", "reason", "blockedBy", "createdAt", "active")
        .doesNotContain("reportId", "releasedAt", "releasedBy", "releaseReason");
    assertThat(required(schemas, "ReportItem"))
        .contains("id", "target", "reasonType", "reasonName", "content", "status", "createdAt")
        .doesNotContain("jobPostId", "jobTitle", "applicationId", "adminComment", "processedAt");
    assertThat(required(schemas, "ReportAdminDetail"))
        .contains("reporter", "target", "status", "createdAt", "dealings", "pastReports")
        .doesNotContain("jobPostId", "jobTitle", "applicationId", "adminComment", "admin")
        .doesNotContain("blockId", "processedAt");
    assertThat(required(schemas, "ReportPartySummary"))
        .containsExactlyInAnyOrder("id", "name", "status")
        .doesNotContain("gradeCode");
    assertThat(required(schemas, "ReportDealing"))
        .containsExactlyInAnyOrder(
            "applicationId",
            "jobPostId",
            "jobTitle",
            "reporterRole",
            "status",
            "appliedAt",
            "noShowDays");
    assertThat(required(schemas, "PastReport"))
        .containsExactlyInAnyOrder(
            "id", "direction", "reasonType", "reasonName", "status", "createdAt");
    assertThat(required(schemas, "BlockMember")).containsExactlyInAnyOrder("id", "name");
    assertThat(required(schemas, "ReportTarget")).containsExactlyInAnyOrder("id", "name");
    assertThat(required(schemas, "ReportAdminSummary")).containsExactlyInAnyOrder("id", "name");

    assertThat(property(schemas, "BlockItem", "releasedAt").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "BlockItem", "reportId").get("type").toString()).contains("null");
    assertThat(property(schemas, "ReportAdminDetail", "jobPostId").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "ReportPartySummary", "gradeCode").get("type").toString())
        .contains("null");
  }

  @Test
  @DisplayName("통계·배치 응답 스키마는 항상 오는 필드를 required로, 비어 있을 수 있는 endedAt을 null 허용으로 드러낸다")
  void statsAndBatchResponseSchemasExposeRequiredAndNullable() throws Exception {
    export();
    Map<String, Map<String, Map<String, Object>>> schemas = schemas();

    assertThat(required(schemas, "StatsRow"))
        .containsExactlyInAnyOrder(
            "month",
            "regionCode",
            "regionName",
            "postedCount",
            "headcountSum",
            "acceptedCount",
            "matchRate",
            "applicationCount",
            "settlementAmount");
    assertThat(required(schemas, "BatchExecutionItem"))
        .containsExactlyInAnyOrder("id", "targetDate", "status", "startedAt", "steps");
    assertThat(required(schemas, "BatchStepItem"))
        .containsExactlyInAnyOrder("name", "status", "readCount", "writeCount", "skipCount");
    assertThat(property(schemas, "BatchExecutionItem", "endedAt").get("type").toString())
        .contains("null");
  }

  @Test
  @DisplayName("지원·근무·정산 응답 스키마는 항상 오는 필드를 required로, 비어 있을 수 있는 필드를 null 허용으로 드러낸다")
  void applicationScheduleAndSettlementResponseSchemasExposeRequiredAndNullable() throws Exception {
    export();
    Map<String, Map<String, Map<String, Object>>> schemas = schemas();

    assertThat(required(schemas, "ApplicationItem"))
        .containsExactlyInAnyOrder(
            "id", "status", "appliedAt", "job", "reviewable", "myReviewWritten", "workDates");
    assertThat(required(schemas, "ApplicationJobSummary"))
        .containsExactlyInAnyOrder(
            "id",
            "title",
            "status",
            "firstWorkDate",
            "lastWorkDate",
            "dailyWage",
            "startTime",
            "restMinutes",
            "regionName");
    assertThat(required(schemas, "ApplicationApplicantSummary"))
        .containsExactlyInAnyOrder("id", "name", "completedCount", "noShowCount90d");
    assertThat(required(schemas, "ApplicationPosterSummary"))
        .containsExactlyInAnyOrder("id", "name");
    assertThat(required(schemas, "ScheduleItem"))
        .containsExactlyInAnyOrder(
            "id",
            "applicationId",
            "workDate",
            "attendance",
            "noShowFrom",
            "checkinAvailable",
            "codeInputAvailable",
            "disputable");
    assertThat(required(schemas, "ScheduleDispute"))
        .containsExactlyInAnyOrder("id", "status", "reason", "createdAt");
    assertThat(required(schemas, "AttendanceResult"))
        .containsExactlyInAnyOrder("schedule", "applicationStatus");
    assertThat(required(schemas, "SettlementItem"))
        .containsExactlyInAnyOrder(
            "id",
            "applicationId",
            "jobTitle",
            "poster",
            "worker",
            "dailyWage",
            "workDays",
            "amount",
            "status",
            "createdAt");
    assertThat(required(schemas, "SettlementParty")).containsExactlyInAnyOrder("id", "name");

    assertThat(property(schemas, "ApplicationItem", "decidedAt").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "ApplicationItem", "cancelReason").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "ApplicationApplicantSummary", "avgRating").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "ApplicationApplicantSummary", "phone").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "ScheduleItem", "checkinCode").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "AttendanceResult", "settlementId").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "SettlementItem", "paidAt").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "SettlementItem", "hourlyWage").get("type").toString())
        .contains("null");
    assertThat(property(schemas, "SettlementItem", "workMinutes").get("type").toString())
        .contains("null");
  }

  @Test
  @DisplayName("처리 전이면 null인 중첩 DTO 프로퍼티는 $ref와 null의 oneOf로 드러난다")
  void nullableNestedDtoPropertiesAreOneOfRefAndNull() throws Exception {
    export();
    Map<String, Map<String, Map<String, Object>>> schemas = schemas();

    assertThat(property(schemas, "ReportAdminDetail", "admin"))
        .isEqualTo(
            Map.of(
                "oneOf",
                List.of(
                    Map.of("$ref", "#/components/schemas/ReportAdminSummary"),
                    Map.of("type", "null"))));
    assertThat(property(schemas, "AttendanceDisputeAdminDetail", "admin"))
        .isEqualTo(
            Map.of(
                "oneOf",
                List.of(
                    Map.of("$ref", "#/components/schemas/DisputeMemberRef"),
                    Map.of("type", "null"))));
    assertThat(property(schemas, "ApplicationItem", "poster"))
        .isEqualTo(
            Map.of(
                "oneOf",
                List.of(
                    Map.of("$ref", "#/components/schemas/ApplicationPosterSummary"),
                    Map.of("type", "null"))));
    assertThat(property(schemas, "ApplicationItem", "applicant"))
        .isEqualTo(
            Map.of(
                "oneOf",
                List.of(
                    Map.of("$ref", "#/components/schemas/ApplicationApplicantSummary"),
                    Map.of("type", "null"))));
    assertThat(property(schemas, "ScheduleItem", "dispute"))
        .isEqualTo(
            Map.of(
                "oneOf",
                List.of(
                    Map.of("$ref", "#/components/schemas/ScheduleDispute"),
                    Map.of("type", "null"))));
  }

  private Map<String, Map<String, Map<String, Object>>> schemas() throws Exception {
    Map<String, Object> doc =
        MAPPER.readValue(
            Files.readString(TARGET, StandardCharsets.UTF_8), new TypeReference<>() {});
    Map<String, Map<String, Object>> components = cast(doc.get("components"));
    return cast(components.get("schemas"));
  }

  private static List<String> required(
      Map<String, Map<String, Map<String, Object>>> schemas, String name) {
    Object required = ((Map<?, ?>) schemas.get(name)).get("required");
    return required == null ? List.of() : cast(required);
  }

  private static Map<String, Object> property(
      Map<String, Map<String, Map<String, Object>>> schemas, String name, String field) {
    Map<String, Map<String, Object>> properties =
        cast(((Map<?, ?>) schemas.get(name)).get("properties"));
    return properties.get(field);
  }

  @SuppressWarnings("unchecked")
  private static <T> T cast(Object value) {
    return (T) value;
  }

  private static String render(String json) throws Exception {
    Map<String, Object> doc = MAPPER.readValue(json, new TypeReference<>() {});
    doc.put("servers", List.of(Map.of("url", "/")));
    return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(doc) + "\n";
  }

  private void export() throws Exception {
    var response =
        mockMvc
            .perform(get("/v3/api-docs").with(user("admin").roles("ADMIN")))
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
