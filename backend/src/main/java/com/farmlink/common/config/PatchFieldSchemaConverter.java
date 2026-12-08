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
    AnnotatedType unwrapped = new AnnotatedType(inner).resolveAsRef(false);
    unwrapped.ctxAnnotations(type.getCtxAnnotations());
    unwrapped.jsonViewAnnotation(type.getJsonViewAnnotation());
    unwrapped.propertyName(type.getPropertyName());
    Schema schema = context.resolve(unwrapped);
    if (schema != null) {
      // OpenAPI 3.1은 nullable 대신 type에 "null"을 더한다.
      if (schema.getTypes() != null && !schema.getTypes().isEmpty()) {
        schema.addType("null");
      } else {
        schema.setNullable(true);
      }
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
