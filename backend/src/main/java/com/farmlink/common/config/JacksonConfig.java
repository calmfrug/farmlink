package com.farmlink.common.config;

import java.util.List;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

@Configuration
public class JacksonConfig {

  private static final List<LogicalType> EMPTY_STRING_AS_NULL =
      List.of(LogicalType.Integer, LogicalType.Float, LogicalType.Boolean, LogicalType.DateTime);

  @Bean
  public JsonMapperBuilderCustomizer emptyStringAsNull() {
    return builder ->
        EMPTY_STRING_AS_NULL.forEach(type ->
            builder.withCoercionConfig(
                type,
                config ->
                    config.setCoercion(CoercionInputShape.EmptyString, CoercionAction.AsNull)));
  }
}
