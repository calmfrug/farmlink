package com.farmlink.member.dto;

public record TemporaryPassword(String temporaryPassword) {

  @Override
  public String toString() {
    return "TemporaryPassword[temporaryPassword=***]";
  }
}
