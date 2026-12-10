package com.farmlink.member.dto;

import jakarta.validation.constraints.NotEmpty;

public record WithdrawRequest(@NotEmpty(message = MemberInputRules.REQUIRED) String password) {

  @Override
  public String toString() {
    return "WithdrawRequest[]";
  }
}
