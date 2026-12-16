package com.farmlink.member.dto;

public sealed interface LoginResult {

  record LoggedIn(MemberMe member) implements LoginResult {}

  record BadCredentials() implements LoginResult {}

  record Locked() implements LoginResult {}

  record Suspended() implements LoginResult {}
}
