package com.farmlink.common.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;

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
    "인천, 인천 서해구 가정로 1, 인천 서해구",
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

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "임동면 사과로 12로 오세요 | 임동면 ***로 오세요",
        "중앙로12번길 5-3 앞 | *** 앞",
        "임동리 산 12-3번지입니다 | ***입니다",
        "임동리 123 | ***",
        "앞으로 3명, 활동 5일, 자리 10개 | 앞으로 3명, 활동 5일, 자리 10개",
        "일당으로 120,000원 드려요 | 일당으로 120,000원 드려요",
        "작업으로 3~5일 걸려요 | 작업으로 3~5일 걸려요",
        "테헤란로 12길 5 앞 | *** 앞",
        "사과로 12가길 5 | ***",
        "임동면 123번지 | ***",
        "마을회관 옆 123-4번지 | 마을회관 옆 ***",
        "사과로  12~14 | ***",
        "사과로 12번 집 | ***번 집",
        "미리 08:30까지, 마무리 12/10까지 | 미리 08:30까지, 마무리 12/10까지",
        "추가로 2인, 별도로 1박, 앞으로 2달, 수확으로 500KG | 추가로 2인, 별도로 1박, 앞으로 2달, 수확으로 500KG",
        "김농부에게 물어보세요 | 김*부에게 물어보세요"
      })
  @DisplayName("[PRV-02] 글에서 이름과 번지를 가리고 인원, 기간, 금액은 그대로 둔다")
  void masksText(String text, String expected) {
    assertThat(PersonalDataMasker.maskText(text, "김농부")).isEqualTo(expected);
  }

  @Test
  @DisplayName("[PRV-02] 한 이름이 다른 이름에 들어 있으면 긴 이름부터 가린다")
  void masksLongerNameFirst() {
    assertThat(PersonalDataMasker.maskText("김철수와 철수", "철수", "김철수")).isEqualTo("김*수와 철*");
  }

  @Test
  @DisplayName("[PRV-02] 글이 null이면 null이다")
  void masksNullText() {
    assertThat(PersonalDataMasker.maskText(null, "김농부")).isNull();
  }

  @Test
  @DisplayName("[PRV-02] 번지가 있는 글을 저장할 때 표시하는 열의 정규식은 PersonalDataMasker와 같다")
  void streetNumberColumnUsesSameRegex() throws Exception {
    String migration =
        new ClassPathResource("db/migration/V69__job_post_has_street_number.sql")
            .getContentAsString(StandardCharsets.UTF_8);

    assertThat(migration)
        .contains("'" + PersonalDataMasker.HIDDEN_NUMBER_IN_SQL.replace("\\", "\\\\") + "'");
  }
}
