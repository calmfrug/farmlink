package com.farmlink.common.dto;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ValueDeserializer;

/** 값은 감싼 타입 T의 역직렬화기로 읽는다. 명시적 null은 NULL, 본문에 없으면 ABSENT다. */
final class PatchFieldDeserializer extends ValueDeserializer<PatchField<?>> {

  private final ValueDeserializer<Object> valueDeserializer;

  PatchFieldDeserializer() {
    this(null);
  }

  private PatchFieldDeserializer(ValueDeserializer<Object> valueDeserializer) {
    this.valueDeserializer = valueDeserializer;
  }

  @Override
  public ValueDeserializer<?> createContextual(DeserializationContext ctxt, BeanProperty property) {
    JavaType wrapper = ctxt.getContextualType();
    JavaType inner =
        wrapper != null && wrapper.containedTypeCount() > 0
            ? wrapper.containedType(0)
            : ctxt.constructType(Object.class);
    // 속성을 넘겨 PatchField 필드의 @JsonFormat 등이 감싼 값에 적용된다.
    return new PatchFieldDeserializer(ctxt.findContextualValueDeserializer(inner, property));
  }

  @Override
  public PatchField<?> deserialize(JsonParser p, DeserializationContext ctxt) {
    ValueDeserializer<Object> deserializer =
        valueDeserializer != null
            ? valueDeserializer
            : ctxt.findRootValueDeserializer(ctxt.constructType(Object.class));
    return PatchField.of(deserializer.deserialize(p, ctxt));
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
