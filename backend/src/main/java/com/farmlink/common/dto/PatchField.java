package com.farmlink.common.dto;

import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * PATCH 본문 필드의 세 상태: 없음(ABSENT), 명시적 null(NULL), 값(VALUE). DTO 필드는 `PatchField.absent()`로 초기화하거나
 * record에 쓴다(없는 필드는 absent로 채워진다).
 */
@JsonDeserialize(using = PatchFieldDeserializer.class)
public final class PatchField<T> {

  public enum State {
    ABSENT,
    NULL,
    VALUE
  }

  private static final PatchField<?> ABSENT = new PatchField<>(State.ABSENT, null);
  private static final PatchField<?> NULL = new PatchField<>(State.NULL, null);

  private final State state;
  private final T value;

  private PatchField(State state, T value) {
    this.state = state;
    this.value = value;
  }

  @SuppressWarnings("unchecked")
  public static <T> PatchField<T> absent() {
    return (PatchField<T>) ABSENT;
  }

  @SuppressWarnings("unchecked")
  public static <T> PatchField<T> nullValue() {
    return (PatchField<T>) NULL;
  }

  public static <T> PatchField<T> of(T value) {
    return value == null ? nullValue() : new PatchField<>(State.VALUE, value);
  }

  public State state() {
    return state;
  }

  public boolean isAbsent() {
    return state == State.ABSENT;
  }

  public boolean isNull() {
    return state == State.NULL;
  }

  public boolean isValue() {
    return state == State.VALUE;
  }

  /** VALUE일 때만 값이 있다. ABSENT·NULL이면 null이다. */
  public T value() {
    return value;
  }
}
