package com.farmlink.member.domain;

import java.util.Locale;

/** 이메일은 앞뒤 공백을 지우고 소문자로 바꿔 저장하고 비교한다(PRD 6절). 가입·로그인·검색·등록이 함께 쓴다. */
public final class EmailNormalizer {

  private EmailNormalizer() {}

  public static String normalize(String email) {
    return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
  }
}
