package com.farmlink.member.dto;

import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;

public record AdminMemberSearchRequest(
    String keyword, MemberStatus status, String gradeCode, MemberType memberType) {

  public AdminMemberSearchRequest {
    gradeCode = gradeCode == null || gradeCode.isBlank() ? null : gradeCode.strip();
  }
}
