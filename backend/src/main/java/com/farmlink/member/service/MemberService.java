package com.farmlink.member.service;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.member.domain.Member;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberService {

  private static final String REGION = "REGION";
  private static final String DUPLICATE_EMAIL = "이미 가입된 이메일입니다.";

  private final MemberMapper mapper;
  private final CommonCodeService commonCodeService;
  private final PasswordEncoder passwordEncoder;
  private final Clock clock;

  public MemberService(
      MemberMapper mapper,
      CommonCodeService commonCodeService,
      PasswordEncoder passwordEncoder,
      Clock clock) {
    this.mapper = mapper;
    this.commonCodeService = commonCodeService;
    this.passwordEncoder = passwordEncoder;
    this.clock = clock;
  }

  /** 일반회원으로 가입한다. 판정은 입력 검사(400) 다음에 중복(409)이다. */
  @Transactional
  public MemberMe signup(SignupRequest request) {
    if (request.regionCode() != null) {
      commonCodeService.requireActive(REGION, request.regionCode(), "regionCode");
    }
    if (mapper.existsByEmail(request.email())) {
      throw duplicateEmail();
    }
    Member member =
        Member.newUser(
            request.email(),
            passwordEncoder.encode(request.password()),
            request.name(),
            request.phone(),
            request.regionCode(),
            LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
    try {
      mapper.insert(member);
    } catch (DuplicateKeyException e) {
      // 동시 가입은 둘 다 위 검사를 지날 수 있다. UNIQUE(email)에 걸린 쪽도 같은 409다.
      throw duplicateEmail();
    }
    return toMemberMe(mapper.findById(member.getId()));
  }

  /** 회원 행을 응답 DTO로 바꾼다. 로그인(AuthService)도 쓴다. */
  MemberMe toMemberMe(Member member) {
    String regionName =
        member.getRegionCode() == null
            ? null
            : commonCodeService.findName(REGION, member.getRegionCode());
    return new MemberMe(
        member.getId(),
        member.getEmail(),
        member.getName(),
        member.getPhone(),
        member.getRegionCode(),
        regionName,
        member.getMemberType(),
        member.getStatus(),
        member.getGradeCode(),
        member.getGradeName(),
        member.getGradeLockedUntil(),
        member.getCreatedAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime());
  }

  private static BusinessException duplicateEmail() {
    return new BusinessException(
        ErrorCode.DUPLICATE, DUPLICATE_EMAIL, List.of(new FieldError("email", DUPLICATE_EMAIL)));
  }
}
