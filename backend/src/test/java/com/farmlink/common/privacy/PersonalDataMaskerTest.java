package com.farmlink.common.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PersonalDataMaskerTest {

  @Test
  @DisplayName("[PRV-02] 이름 김철·김민수·남궁민수·탈퇴회원을 가리면 김*, 김*수, 남**수, 탈퇴회원이고 null은 null이다")
  void masksNames() {
    assertThat(PersonalDataMasker.maskName("김철")).isEqualTo("김*");
    assertThat(PersonalDataMasker.maskName("김민수")).isEqualTo("김*수");
    assertThat(PersonalDataMasker.maskName("남궁민수")).isEqualTo("남**수");
    assertThat(PersonalDataMasker.maskName("탈퇴회원")).isEqualTo("탈퇴회원");
    assertThat(PersonalDataMasker.maskName(null)).isNull();
  }

  @Test
  @DisplayName("[PRV-02] 이름은 코드포인트 단위로 세어 서로게이트 쌍이 깨지지 않는다")
  void masksNameByCodePoint() {
    assertThat(PersonalDataMasker.maskName("😀김")).isEqualTo("😀*");
  }

  @Test
  @DisplayName(
      "[PRV-02] 이메일 fam@example.com·fa@example.com·f@example.com을 가리면 fa***@example.com, f***@example.com, f***@example.com이다")
  void masksEmails() {
    assertThat(PersonalDataMasker.maskEmail("fam@example.com")).isEqualTo("fa***@example.com");
    assertThat(PersonalDataMasker.maskEmail("fa@example.com")).isEqualTo("f***@example.com");
    assertThat(PersonalDataMasker.maskEmail("f@example.com")).isEqualTo("f***@example.com");
    assertThat(PersonalDataMasker.maskEmail(null)).isNull();
  }

  @Test
  @DisplayName("[PRV-02] 이메일은 마지막 @를 기준으로 나눈다")
  void masksEmailAtLastAt() {
    assertThat(PersonalDataMasker.maskEmail("fam@sub@example.com")).isEqualTo("fa***@example.com");
  }

  @Test
  @DisplayName(
      "[PRV-02] 전화번호 010-1234-5678·01012345678·null을 가리면 ***-****-5678, *******5678, null이다")
  void masksPhones() {
    assertThat(PersonalDataMasker.maskPhone("010-1234-5678")).isEqualTo("***-****-5678");
    assertThat(PersonalDataMasker.maskPhone("01012345678")).isEqualTo("*******5678");
    assertThat(PersonalDataMasker.maskPhone(null)).isNull();
  }
}
