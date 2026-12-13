package com.farmlink.common.config;

import com.farmlink.common.security.LoginMember;
import io.swagger.v3.oas.models.media.Schema;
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

  @Bean
  OpenApiCustomizer nullableRefAsOneOf() {
    return openApi -> {
      if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
        return;
      }
      openApi.getComponents().getSchemas().values().forEach(OpenApiConfig::replaceNullableRefs);
    };
  }

  private static void replaceNullableRefs(Schema<?> schema) {
    if (schema.getProperties() == null) {
      return;
    }
    schema
        .getProperties()
        .replaceAll((name, property) -> {
          boolean nullableRef =
              property.get$ref() != null
                  && property.getTypes() != null
                  && property.getTypes().contains("null");
          if (!nullableRef) {
            return property;
          }
          Schema<Object> union = new Schema<>();
          union.addOneOfItem(new Schema<Object>().$ref(property.get$ref()));
          union.addOneOfItem(new Schema<Object>().types(Set.of("null")));
          return union;
        });
  }
}
