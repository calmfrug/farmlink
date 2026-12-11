package com.farmlink.grade.service;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.dto.GradeHistoryItem;
import com.farmlink.grade.mapper.GradeMapper;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import org.springframework.stereotype.Service;

@Service
public class GradeService {

  private final GradeMapper mapper;
  private final MemberService memberService;
  private final MemberAdminService memberAdminService;
  private final Clock clock;

  public GradeService(
      GradeMapper mapper,
      MemberService memberService,
      MemberAdminService memberAdminService,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.memberAdminService = memberAdminService;
    this.clock = clock;
  }

  public MemberAdminDetail assign(Long memberId, GradeAssignRequest request, Long adminId) {
    throw new UnsupportedOperationException();
  }

  public PageResponse<GradeHistoryItem> getHistory(Long memberId, PageRequest page) {
    throw new UnsupportedOperationException();
  }
}
