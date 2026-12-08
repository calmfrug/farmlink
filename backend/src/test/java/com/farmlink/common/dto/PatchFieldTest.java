package com.farmlink.common.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PatchFieldTest {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  static class Dto {
    public PatchField<String> phone = PatchField.absent();
  }

  record RecordDto(PatchField<String> phone) {}

  @Test
  @DisplayName("본문 {}은 없음 상태다")
  void absent() throws Exception {
    assertThat(MAPPER.readValue("{}", Dto.class).phone.state()).isEqualTo(PatchField.State.ABSENT);
  }

  @Test
  @DisplayName("본문 {\"phone\": null}은 명시적 null 상태다")
  void explicitNull() throws Exception {
    assertThat(MAPPER.readValue("{\"phone\": null}", Dto.class).phone.state())
        .isEqualTo(PatchField.State.NULL);
  }

  @Test
  @DisplayName("본문 {\"phone\": \"010-1234-5678\"}은 값 상태다")
  void value() throws Exception {
    PatchField<String> f = MAPPER.readValue("{\"phone\": \"010-1234-5678\"}", Dto.class).phone;

    assertThat(f.state()).isEqualTo(PatchField.State.VALUE);
    assertThat(f.value()).isEqualTo("010-1234-5678");
  }

  @Test
  @DisplayName("record DTO도 없음, 명시적 null, 값을 구분한다")
  void recordDto() throws Exception {
    assertThat(MAPPER.readValue("{}", RecordDto.class).phone().isAbsent()).isTrue();
    assertThat(MAPPER.readValue("{\"phone\":null}", RecordDto.class).phone().isNull()).isTrue();
    assertThat(MAPPER.readValue("{\"phone\":\"x\"}", RecordDto.class).phone().value())
        .isEqualTo("x");
  }
}
