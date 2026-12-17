package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.member.service.HistoryPhoneCipher;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class HistoryPhoneCipherTest {

  private static final String KEY_1 = keyOf('0');
  private static final PhoneCipher PHONE_CIPHER = new PhoneCipher("1=" + KEY_1, 1);
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final HistoryPhoneCipher CIPHER = new HistoryPhoneCipher(PHONE_CIPHER, JSON);

  @Test
  @DisplayName(
      "[PRV-01] Given phone.before·after와 다른 키가 있는 changes JSON, When encrypt, Then phone의 null 아닌 값만 v1: 암호문이 되고 다른 키와 null은 그대로다")
  void encryptTransformsPhoneValuesAndKeepsOtherFields() {
    String changes =
        "{\"email\":{\"before\":\"a@farm.com\",\"after\":\"b@farm.com\"},"
            + "\"name\":{\"before\":\"김농부\",\"after\":\"박농부\"},"
            + "\"phone\":{\"before\":\"010-1111-1111\",\"after\":null},"
            + "\"regionCode\":{\"before\":\"46\",\"after\":\"11\"}}";

    String encrypted = CIPHER.encrypt(changes);
    JsonNode root = JSON.readTree(encrypted);

    assertThat(root.get("email").get("before").asString()).isEqualTo("a@farm.com");
    assertThat(root.get("email").get("after").asString()).isEqualTo("b@farm.com");
    assertThat(root.get("name").get("after").asString()).isEqualTo("박농부");
    assertThat(root.get("regionCode").get("after").asString()).isEqualTo("11");
    assertThat(root.get("phone").get("before").asString()).startsWith("v1:");
    assertThat(PHONE_CIPHER.decrypt(root.get("phone").get("before").asString()))
        .isEqualTo("010-1111-1111");
    assertThat(root.get("phone").get("after").isNull()).isTrue();
    assertThat(encrypted).doesNotContain("010-1111-1111");
  }

  @Test
  @DisplayName(
      "[PRV-01] Given 평문과 암호문이 섞인 changes JSON, When decrypt, Then phone.before·after가 모두 평문이다")
  void decryptReadsPlaintextAndCiphertext() {
    String mixed =
        "{\"phone\":{\"before\":\"010-1111-1111\",\"after\":\""
            + PHONE_CIPHER.encrypt("010-2222-2222")
            + "\"}}";

    JsonNode root = JSON.readTree(CIPHER.decrypt(mixed));

    assertThat(root.get("phone").get("before").asString()).isEqualTo("010-1111-1111");
    assertThat(root.get("phone").get("after").asString()).isEqualTo("010-2222-2222");
  }

  @Test
  @DisplayName(
      "[PRV-01] Given null이거나 phone 키가 없는 changes, When encrypt와 decrypt, Then 입력 문자열을 그대로 돌려준다")
  void keepsNullAndJsonWithoutPhoneUnchanged() {
    String noPhone = "{\"gradeCode\":{\"before\":\"SPROUT\",\"after\":\"NORMAL\"}}";
    String nullPhone = "{\"phone\":{\"before\":null,\"after\":null}}";

    assertThat(CIPHER.encrypt(null)).isNull();
    assertThat(CIPHER.decrypt(null)).isNull();
    assertThat(CIPHER.encrypt(noPhone)).isEqualTo(noPhone);
    assertThat(CIPHER.decrypt(noPhone)).isEqualTo(noPhone);
    assertThat(CIPHER.encrypt(nullPhone)).isEqualTo(nullPhone);
    assertThat(CIPHER.decrypt(nullPhone)).isEqualTo(nullPhone);
  }

  private static String keyOf(char value) {
    return Base64.getEncoder()
        .encodeToString(String.valueOf(value).repeat(32).getBytes(StandardCharsets.UTF_8));
  }
}
