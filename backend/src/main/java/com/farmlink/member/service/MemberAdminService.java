package com.farmlink.member.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.EmailNormalizer;
import com.farmlink.member.domain.Member;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.member.dto.MemberActivity;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.mapper.MemberMapper;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberAdminService {

  private final MemberMapper mapper;
  private final MemberService memberService;

  public MemberAdminService(MemberMapper mapper, MemberService memberService) {
    this.mapper = mapper;
    this.memberService = memberService;
  }

  @Transactional(readOnly = true)
  public PageResponse<MemberAdminDetail> search(
      AdminMemberSearchRequest request, PageRequest page) {
    String keyword = normalizeKeyword(request.keyword());
    List<MemberAdminDetail> content =
        mapper.search(request, keyword, page.size(), page.offset()).stream()
            .map(member -> toDetail(member, null))
            .toList();
    return PageResponse.of(content, page, mapper.countSearch(request, keyword));
  }

  @Transactional(readOnly = true)
  public MemberAdminDetail get(Long memberId) {
    Member member = mapper.findAdminDetailById(memberId);
    if (member == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return toDetail(member, mapper.findActivity(memberId));
  }

  private MemberAdminDetail toDetail(Member member, MemberActivity activity) {
    return MemberAdminDetail.of(
        memberService.toMemberMe(member),
        toOffset(member.getWithdrawnAt()),
        member.getLoginFailCount(),
        toOffset(member.getLoginLockedUntil()),
        activity);
  }

  private static OffsetDateTime toOffset(LocalDateTime value) {
    return value == null ? null : value.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }

  private static String normalizeKeyword(String keyword) {
    String normalized = EmailNormalizer.normalize(keyword);
    return normalized == null || normalized.isEmpty() ? null : escapeLike(normalized);
  }

  private static String escapeLike(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
