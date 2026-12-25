package com.farmlink.member.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TotpTest {

  private static final byte[] RFC_SECRET =
      "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
  private static final long NOW = 1_111_111_111L;
  private static final String RFC_BASE32 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

  @ParameterizedTest
  @CsvSource({
    "59, 287082",
    "1111111109, 081804",
    "1111111111, 050471",
    "1234567890, 005924",
    "2000000000, 279037",
    "20000000000, 353130"
  })
  @DisplayName("[MEM-13] RFC 6238 부록 B의 SHA1 시험 벡터와 같은 인증번호(8자리 값의 끝 6자리)를 만든다")
  void rfc6238Vectors(long epochSecond, String expected) {
    assertThat(TotpCodes.at(RFC_SECRET, epochSecond)).isEqualTo(expected);
  }

  @Test
  @DisplayName("[MEM-13] JVM 기본 로캘이 다른 숫자를 써도 인증번호는 ASCII 숫자다")
  void codeIgnoresDefaultLocale() {
    Locale previous = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("th-TH-u-nu-thai"));
      assertThat(Totp.code(RFC_SECRET, 59 / 30)).isEqualTo("287082");
      assertThat(Totp.matchingStep(RFC_SECRET, "287082", 59, null)).hasValue(1);
    } finally {
      Locale.setDefault(previous);
    }
  }

  @Test
  @DisplayName("[MEM-13] 지금 간격과 앞뒤 한 간격의 번호는 받고, 두 간격 떨어진 번호는 받지 않는다")
  void acceptsOneStepEitherSide() {
    long step = NOW / 30;
    assertThat(Totp.matchingStep(RFC_SECRET, Totp.code(RFC_SECRET, step - 1), NOW, null))
        .hasValue(step - 1);
    assertThat(Totp.matchingStep(RFC_SECRET, Totp.code(RFC_SECRET, step), NOW, null))
        .hasValue(step);
    assertThat(Totp.matchingStep(RFC_SECRET, Totp.code(RFC_SECRET, step + 1), NOW, null))
        .hasValue(step + 1);
    assertThat(Totp.matchingStep(RFC_SECRET, Totp.code(RFC_SECRET, step - 2), NOW, null)).isEmpty();
    assertThat(Totp.matchingStep(RFC_SECRET, Totp.code(RFC_SECRET, step + 2), NOW, null)).isEmpty();
    assertThat(Totp.matchingStep(RFC_SECRET, TotpCodes.wrong(RFC_SECRET, NOW), NOW, null))
        .isEmpty();
  }

  @Test
  @DisplayName("[MEM-13] 마지막으로 받은 간격 이하의 번호는 맞아도 받지 않는다")
  void rejectsUsedStep() {
    long step = NOW / 30;
    String code = Totp.code(RFC_SECRET, step);

    assertThat(Totp.matchingStep(RFC_SECRET, code, NOW, step)).isEmpty();
    assertThat(Totp.matchingStep(RFC_SECRET, code, NOW, step + 1)).isEmpty();
    assertThat(Totp.matchingStep(RFC_SECRET, code, NOW, step - 1)).hasValue(step);
  }

  @Test
  @DisplayName("[MEM-13] 설정 키는 RFC 4648 Base32이고 20바이트 비밀값은 32자다")
  void base32() {
    assertThat(Totp.base32("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
    assertThat(Totp.base32(RFC_SECRET)).isEqualTo(RFC_BASE32);
    assertThat(Totp.newSecret()).hasSize(20);
  }

  @Test
  @DisplayName("[MEM-13] 인증 앱 주소는 발급자 farmlink와 이메일, 설정 키, SHA1·6자리·30초를 담는다")
  void otpauthUri() {
    assertThat(Totp.otpauthUri("admin+ops@farm.com", RFC_SECRET))
        .isEqualTo(
            "otpauth://totp/farmlink:admin%2Bops%40farm.com?secret="
                + RFC_BASE32
                + "&issuer=farmlink&algorithm=SHA1&digits=6&period=30");
  }
}
