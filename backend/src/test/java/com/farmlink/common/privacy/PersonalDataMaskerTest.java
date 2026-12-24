package com.farmlink.common.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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

  @ParameterizedTest
  @CsvSource({
    "경북, 경북 안동시 임동면 사과로 12, 경북 안동시",
    "경북, 경상북도 안동시 임동면 사과로 12, 경북 안동시",
    "경기, 경기 성남시 분당구 판교로 1, 경기 성남시",
    "서울, 서울특별시 강남구 테헤란로 1, 서울 강남구",
    "세종, 세종특별자치시 한누리대로 1, 세종",
    "경북, 안동시 임동면 사과로 12, 경북 안동시",
    "경북, 임동면 사과로 12, 경북",
    "경북, 경북 김민구 농장 옆 12-3, 경북",
    "경북, 경북 안동시 김민구 농장, 경북 안동시",
    "충남, 충남 아산시 배방지구 3블록, 충남 아산시",
    "경북, 경북대 입구, 경북",
    "경북, 포도 김민구 농장, 경북",
    "경북, 김민구 농장 옆 12-3, 경북",
    "경북, 삭제된 주소, 경북"
  })
  @DisplayName("[PRV-02] 주소는 지역 이름과 그 지역의 시군구만 남기고, 시군구가 없으면 지역 이름만 남긴다")
  void masksAddress(String regionName, String address, String expected) {
    assertThat(PersonalDataMasker.maskAddress(regionName, address)).isEqualTo(expected);
  }
}
