package com.farmlink.common.config;

import com.farmlink.common.security.LoginMember;
import io.swagger.v3.oas.models.media.Schema;
import java.util.List;
import java.util.Set;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

  // default-flat-param-object가 켜져 있어 인증 주체 record의 필드가 query 파라미터로 펼쳐진다.
  static {
    SpringDocUtils.getConfig().addRequestWrapperToIgnore(LoginMember.class);
  }

  // springdoc은 @Schema(nullable = true)인 $ref 프로퍼티에 $ref와 type: null을 나란히 붙여 3.1에서 만족할 수 없는 스키마를
  // 만든다.
  @Bean
  OpenApiCustomizer nullableRefAsOneOf() {
    return openApi -> {
      if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
        return;
      }
      openApi.getComponents().getSchemas().values().forEach(OpenApiConfig::replaceNullableRefs);
    };
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void replaceNullableRefs(Schema<?> schema) {
    if (schema.getProperties() == null) {
      return;
    }
    schema
        .getProperties()
        .replaceAll((name, property) -> {
          Schema<?> value = property;
          boolean nullableRef =
              value.get$ref() != null
                  && value.getTypes() != null
                  && value.getTypes().contains("null");
          if (!nullableRef) {
            return value;
          }
          Schema ref = new Schema<>().$ref(value.get$ref());
          Schema nullType = new Schema<>().types(Set.of("null"));
          return new Schema<>().oneOf(List.of(ref, nullType));
        });
  }
}
