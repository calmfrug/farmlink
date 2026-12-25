package com.farmlink.member.dto;

public sealed interface LoginResult {

  record LoggedIn(MemberMe member, int credentialVersion) implements LoginResult {}

  record BadCredentials() implements LoginResult {}

  record Locked() implements LoginResult {}

  record Suspended() implements LoginResult {}

  record PasswordExpired() implements LoginResult {}

  record OtpRequired() implements LoginResult {}

  record OtpInvalid() implements LoginResult {}
}
