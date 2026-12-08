package com.farmlink.common.config;

import com.farmlink.common.dto.PatchField;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Iterator;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JavaType;

/** springdoc 문서에서 PatchField&lt;T&gt;를 감싼 타입 T의 스키마(nullable)로 보여 준다. */
@Component
class PatchFieldSchemaConverter implements ModelConverter {

  @Override
  @SuppressWarnings("rawtypes")
  public Schema resolve(
      AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
    Type inner = innerType(type.getType());
    if (inner == null) {
      return chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
    }
    AnnotatedType unwrapped =
        new AnnotatedType(inner)
            .resolveAsRef(type.isResolveAsRef())
            .resolveEnumAsRef(type.isResolveEnumAsRef())
            .ctxAnnotations(type.getCtxAnnotations())
            .jsonViewAnnotation(type.getJsonViewAnnotation())
            .propertyName(type.getPropertyName())
            .parent(type.getParent())
            .components(type.getComponents())
            .schemaProperty(type.isSchemaProperty())
            .skipOverride(type.isSkipOverride())
            .skipSchemaName(type.isSkipSchemaName())
            .skipJsonIdentity(type.isSkipJsonIdentity())
            .includePropertiesWithoutJSONView(type.isIncludePropertiesWithoutJSONView());
    Schema original = context.resolve(unwrapped);
    if (original == null) {
      return null;
    }
    // 원본은 공유 컴포넌트일 수 있으므로 바꾸지 않고 null 허용 스키마를 새로 만든다.
    Schema schema;
    if (original.get$ref() == null
        && original.getTypes() != null
        && !original.getTypes().isEmpty()
        && original.getAnyOf() == null) {
      schema = deepCopy(original);
      if (schema.getEnum() != null && !schema.getEnum().contains(null)) {
        java.util.List<Object> values = new java.util.ArrayList<>(schema.getEnum());
        values.add(null);
        schema.setEnum(values);
      }
      schema.addType("null");
    } else {
      Schema nullSchema = new Schema<>();
      nullSchema.addType("null");
      schema = new Schema<>();
      schema.addAnyOfItem(original);
      schema.addAnyOfItem(nullSchema);
    }
    return schema;
  }

  /** 원본 속성을 빠짐없이 복사한다. 원본(공유 컴포넌트일 수 있음)은 바꾸지 않는다. */
  @SuppressWarnings("rawtypes")
  private static Schema deepCopy(Schema original) {
    try {
      var mapper = io.swagger.v3.core.util.Json31.mapper();
      return mapper.readValue(mapper.writeValueAsString(original), Schema.class);
    } catch (Exception e) {
      throw new IllegalStateException("스키마 복사 실패", e);
    }
  }

  private static Type innerType(Type type) {
    if (type instanceof JavaType jt) {
      if (jt.getRawClass() == PatchField.class && jt.containedTypeCount() > 0) {
        return jt.containedType(0);
      }
      return null;
    }
    if (type instanceof ParameterizedType pt && pt.getRawType() == PatchField.class) {
      return pt.getActualTypeArguments()[0];
    }
    return null;
  }
}
