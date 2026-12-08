package com.farmlink.common.dto;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ValueDeserializer;

/** 값은 감싼 타입 T의 역직렬화기로 읽는다. 명시적 null은 NULL, 본문에 없으면 ABSENT다. */
final class PatchFieldDeserializer extends ValueDeserializer<PatchField<?>> {

  private final JavaType valueType;

  PatchFieldDeserializer() {
    this(null);
  }

  private PatchFieldDeserializer(JavaType valueType) {
    this.valueType = valueType;
  }

  @Override
  public ValueDeserializer<?> createContextual(DeserializationContext ctxt, BeanProperty property) {
    JavaType wrapper = property != null ? property.getType() : ctxt.getContextualType();
    JavaType inner =
        wrapper != null && wrapper.containedTypeCount() > 0
            ? wrapper.containedType(0)
            : ctxt.constructType(Object.class);
    return new PatchFieldDeserializer(inner);
  }

  @Override
  public PatchField<?> deserialize(JsonParser p, DeserializationContext ctxt) {
    JavaType type = valueType != null ? valueType : ctxt.constructType(Object.class);
    Object value = ctxt.readValue(p, type);
    return PatchField.of(value);
  }

  @Override
  public PatchField<?> getNullValue(DeserializationContext ctxt) {
    return PatchField.nullValue();
  }

  @Override
  public Object getAbsentValue(DeserializationContext ctxt) {
    return PatchField.absent();
  }
}
