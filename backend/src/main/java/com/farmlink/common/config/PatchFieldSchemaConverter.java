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
      schema = new Schema<>();
      schema.setSpecVersion(original.getSpecVersion());
      schema.setTypes(new java.util.LinkedHashSet<>(original.getTypes()));
      schema.setFormat(original.getFormat());
      schema.setDescription(original.getDescription());
      schema.setEnum(original.getEnum());
      schema.setMinLength(original.getMinLength());
      schema.setMaxLength(original.getMaxLength());
      schema.setPattern(original.getPattern());
      schema.setMinimum(original.getMinimum());
      schema.setMaximum(original.getMaximum());
      schema.setItems(original.getItems());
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
