package com.farmlink.job.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JobSearchRequestTest {

  @ParameterizedTest
  @ValueSource(strings = {"to", "in", "SmartFarm"})
  @DisplayName("[JOB-03] 영문자가 든 검색어는 FULLTEXT로 판정하지 않고 LIKE로 판정한다")
  void englishKeywordFallsBackToLike(String keyword) {
    assertThat(request(keyword).fulltextPhrase()).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"사과", "2026", "사과 수확"})
  @DisplayName("[JOB-03] 한글·숫자로 된 2자 이상 낱말 검색어는 큰따옴표 구절로 FULLTEXT 판정한다")
  void koreanAndDigitsUseFulltextPhrase(String keyword) {
    assertThat(request(keyword).fulltextPhrase()).isEqualTo("\"" + keyword + "\"");
  }

  @ParameterizedTest
  @ValueSource(strings = {"소", "소 백신", "100%", "\"사과\"", "사과\t수확", "ㅅㅏ과"})
  @DisplayName("[JOB-03] 1자 낱말·기호·탭·자모가 든 검색어는 FULLTEXT로 판정하지 않는다")
  void singleCharOrSymbolFallsBackToLike(String keyword) {
    assertThat(request(keyword).fulltextPhrase()).isNull();
  }

  @Test
  @DisplayName("[JOB-03] keyword가 없으면 FULLTEXT 구절도 없다")
  void nullKeywordHasNoPhrase() {
    assertThat(request(null).fulltextPhrase()).isNull();
  }

  private static JobSearchRequest request(String keyword) {
    return new JobSearchRequest(
        keyword, null, null, null, null, null, null, null, null, null, null, null);
  }
}
