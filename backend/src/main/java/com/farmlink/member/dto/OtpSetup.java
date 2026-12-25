package com.farmlink.member.dto;

public record OtpSetup(String secret, String otpauthUri) {

  @Override
  public String toString() {
    return "OtpSetup[secret=***]";
  }
}
