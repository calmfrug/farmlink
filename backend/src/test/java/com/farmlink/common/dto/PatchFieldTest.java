package com.farmlink.common.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalTime;
import java.util.List;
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
  @DisplayName("record DTO는 본문 {}을 없음 상태로 읽는다")
  void recordAbsent() throws Exception {
    assertThat(MAPPER.readValue("{}", RecordDto.class).phone().isAbsent()).isTrue();
  }

  @Test
  @DisplayName("record DTO는 명시적 null을 null 상태로 읽는다")
  void recordNull() throws Exception {
    assertThat(MAPPER.readValue("{\"phone\":null}", RecordDto.class).phone().isNull()).isTrue();
  }

  @Test
  @DisplayName("record DTO는 값을 값 상태로 읽는다")
  void recordValue() throws Exception {
    assertThat(MAPPER.readValue("{\"phone\":\"x\"}", RecordDto.class).phone().value())
        .isEqualTo("x");
  }

  record TimeDto(@JsonFormat(pattern = "HH.mm") PatchField<LocalTime> at) {}

  record ListDto(List<PatchField<Integer>> items) {}

  @Test
  @DisplayName("PatchField 필드의 @JsonFormat이 감싼 값에 적용된다")
  void jsonFormatApplied() throws Exception {
    TimeDto dto = MAPPER.readValue("{\"at\":\"09.30\"}", TimeDto.class);

    assertThat(dto.at().value()).isEqualTo(LocalTime.of(9, 30));
  }

  @Test
  @DisplayName("컨테이너 안의 PatchField도 감싼 타입으로 읽는다")
  void insideContainer() throws Exception {
    ListDto dto = MAPPER.readValue("{\"items\":[1,null]}", ListDto.class);

    assertThat(dto.items().get(0).value()).isEqualTo(1);
    assertThat(dto.items().get(1).isNull()).isTrue();
  }
}
