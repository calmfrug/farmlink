package com.farmlink.common.privacy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PhoneCipherTest {

  private static final String PHONE = "010-1234-5678";
  private static final String KEY_1 = keyOf('0');
  private static final String KEY_2 = keyOf('2');
  private static final PhoneCipher CIPHER_V1 = new PhoneCipher("1=" + KEY_1, 1);

  @Test
  @DisplayName(
      "[PRV-01] Given PhoneCipher와 평문 전화번호, When 암호화 후 복호화, Then 원래 값이고 같은 번호를 두 번 암호화한 값은 서로 다르며 둘 다 v1:로 시작한다")
  void encryptThenDecryptReturnsOriginalAndUsesNewIv() {
    String first = CIPHER_V1.encrypt(PHONE);
    String second = CIPHER_V1.encrypt(PHONE);

    assertThat(first).startsWith("v1:").isNotEqualTo(second);
    assertThat(second).startsWith("v1:");
    assertThat(CIPHER_V1.decrypt(first)).isEqualTo(PHONE);
    assertThat(CIPHER_V1.decrypt(second)).isEqualTo(PHONE);
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 키 1과 키 2가 있고 활성이 2, When 키 1로 만든 암호문을 복호화, Then 원래 값이고 새로 암호화한 값은 v2:로 시작한다")
  void decryptsOldVersionAndEncryptsWithActiveVersion() {
    PhoneCipher active2 = new PhoneCipher("1=" + KEY_1 + ",2=" + KEY_2, 2);
    String old = CIPHER_V1.encrypt(PHONE);

    assertThat(active2.decrypt(old)).isEqualTo(PHONE);
    assertThat(active2.encrypt(PHONE)).startsWith("v2:");
    assertThat(active2.activePrefix()).isEqualTo("v2:");
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 암호문의 한 글자를 바꾼 값이나 목록에 없는 버전(v9:)의 값, When 복호화, Then 예외이고 메시지에 전화번호와 저장 값이 없다")
  void tamperedOrUnknownVersionFailsWithoutLeakingValues() {
    String stored = CIPHER_V1.encrypt(PHONE);
    int separator = stored.indexOf(':');
    String payload = stored.substring(separator + 1);
    int middle = payload.length() / 2;
    char replacement = payload.charAt(middle) == 'A' ? 'B' : 'A';
    String tampered =
        stored.substring(0, separator + 1)
            + payload.substring(0, middle)
            + replacement
            + payload.substring(middle + 1);
    String unknown = "v9:" + payload;

    for (String value : List.of(tampered, unknown)) {
      assertThatThrownBy(() -> CIPHER_V1.decrypt(value))
          .isInstanceOf(IllegalStateException.class)
          .satisfies(error -> {
            assertThat(messages(error)).noneMatch(message -> message.contains(PHONE));
            assertThat(messages(error)).noneMatch(message -> message.contains(payload));
          });
    }
  }

  @Test
  @DisplayName("[PRV-01] Given 평문 전화번호(: 없음), When decrypt, Then 같은 값을 돌려준다")
  void plaintextIsReturnedUnchanged() {
    assertThat(CIPHER_V1.decrypt(PHONE)).isEqualTo(PHONE);
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 활성 버전 키가 없거나 키가 32바이트가 아니거나 형식이 틀린 설정, When PhoneCipher를 만들면, Then 예외이고 메시지에 키 값이 없다")
  void invalidKeyConfigurationFailsWithoutLeakingKeys() {
    String shortKey = Base64.getEncoder().encodeToString("short".getBytes(StandardCharsets.UTF_8));

    record Invalid(String keys, int activeVersion) {}
    List<Invalid> invalid =
        List.of(
            new Invalid(KEY_1, 1),
            new Invalid("1=" + KEY_1, 2),
            new Invalid("1=" + shortKey, 1),
            new Invalid("1=" + KEY_1 + ",1=" + KEY_2, 1));

    for (Invalid config : invalid) {
      assertThatThrownBy(() -> new PhoneCipher(config.keys(), config.activeVersion()))
          .isInstanceOf(IllegalStateException.class)
          .satisfies(error -> {
            assertThat(messages(error)).noneMatch(message -> message.contains(KEY_1));
            assertThat(messages(error)).noneMatch(message -> message.contains(KEY_2));
            assertThat(messages(error)).noneMatch(message -> message.contains(shortKey));
          });
    }
  }

  private static String keyOf(char value) {
    return Base64.getEncoder()
        .encodeToString(String.valueOf(value).repeat(32).getBytes(StandardCharsets.UTF_8));
  }

  private static List<String> messages(Throwable throwable) {
    List<String> messages = new ArrayList<>();
    Throwable current = throwable;
    while (current != null) {
      if (current.getMessage() != null) {
        messages.add(current.getMessage());
      }
      current = current.getCause();
    }
    return messages;
  }
}
