package com.farmlink.common.security;

/**
 * 로그인한 회원의 인증 주체. 세션의 SecurityContext와 SessionRegistry 키로 쓴다(record라 값으로 비교한다). common은 member 패키지의
 * enum을 쓰지 않으므로 memberType은 문자열(USER, ADMIN)이다.
 */
public record LoginMember(Long id, String memberType) {}
