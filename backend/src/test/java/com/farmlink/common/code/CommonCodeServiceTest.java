package com.farmlink.common.code;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class CommonCodeServiceTest extends IntegrationTestBase {

  @Autowired CommonCodeService service;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("[ADM-01] 사용 중인 코드는 requireActive를 통과한다")
  void activeCodePasses() {
    assertThatCode(() -> service.requireActive("CROP", "APPLE", "cropCode"))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("[ADM-01] 사용 안 함 코드는 400 INVALID_INPUT이다")
  void inactiveCodeFails() {
    disableCode("APPLE");

    assertInvalidCropCode("APPLE");
  }

  @ParameterizedTest
  @CsvSource({"NOPE", "HARVEST", "apple"})
  @DisplayName("[ADM-01] 없는 코드, 다른 그룹의 코드, 대소문자가 다른 코드는 400 INVALID_INPUT이다")
  void unknownCodeFails(String code) {
    assertInvalidCropCode(code);
  }

  @Test
  @DisplayName("[ADM-01] 그룹이 사용 안 함이면 그 코드는 400 INVALID_INPUT이다")
  void inactiveGroupFails() {
    disableCropGroup();

    assertInvalidCropCode("APPLE");
  }

  @Test
  @DisplayName("[ADM-01] 그룹이 사용 안 함이어도 findNameIncludingInactive는 이름을 준다")
  void findNameIgnoresGroupUseYn() {
    disableCropGroup();

    assertThat(service.findNameIncludingInactive("CROP", "APPLE")).isEqualTo("사과");
  }

  @Test
  @DisplayName("[ADM-01] 사용 안 함 코드도 findNameIncludingInactive는 이름을 준다")
  void findNameIgnoresCodeUseYn() {
    disableCode("APPLE");

    assertThat(service.findNameIncludingInactive("CROP", "APPLE")).isEqualTo("사과");
  }

  private void assertInvalidCropCode(String code) {
    BusinessException e =
        catchThrowableOfType(
            BusinessException.class, () -> service.requireActive("CROP", code, "cropCode"));

    assertThat(e).isNotNull();
    assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_INPUT);
    assertThat(e.fieldErrors()).extracting(FieldError::field).containsExactly("cropCode");
  }

  private void disableCode(String code) {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'CROP' AND code = ?", code);
  }

  private void disableCropGroup() {
    jdbc.update("UPDATE common_code_group SET use_yn = 'N' WHERE group_code = 'CROP'");
  }
}
