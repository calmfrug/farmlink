package com.farmlink.member.service;

import com.farmlink.admin.domain.AccessAction;
import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.privacy.PersonalDataMasker;
import com.farmlink.common.search.LikeEscaper;
import com.farmlink.member.domain.EmailNormalizer;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberHistoryAction;
import com.farmlink.member.domain.MemberHistoryChanges;
import com.farmlink.member.domain.MemberHistoryRow;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberPasswordResetEvent;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberSuspendedEvent;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.domain.MemberWithdrawnEvent;
import com.farmlink.member.dto.AdminMemberCreateRequest;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.member.dto.AdminMemberUpdateRequest;
import com.farmlink.member.dto.MemberActivity;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.dto.MemberHistoryItem;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
public class MemberAdminService {

  private static final String REGION = "REGION";

  private final MemberMapper mapper;
  private final MemberHistoryMapper historyMapper;
  private final MemberService memberService;
  private final CommonCodeService commonCodeService;
  private final JsonMapper jsonMapper;
  private final Clock clock;
  private final ApplicationEventPublisher events;
  private final AdminAccessLogService accessLogService;
  private final PasswordAttemptLimiter attemptLimiter;

  public MemberAdminService(
      MemberMapper mapper,
      MemberHistoryMapper historyMapper,
      MemberService memberService,
      CommonCodeService commonCodeService,
      JsonMapper jsonMapper,
      Clock clock,
      ApplicationEventPublisher events,
      AdminAccessLogService accessLogService,
      PasswordAttemptLimiter attemptLimiter) {
    this.mapper = mapper;
    this.historyMapper = historyMapper;
    this.memberService = memberService;
    this.commonCodeService = commonCodeService;
    this.jsonMapper = jsonMapper;
    this.clock = clock;
    this.events = events;
    this.accessLogService = accessLogService;
    this.attemptLimiter = attemptLimiter;
  }

  @Transactional(readOnly = true)
  public PageResponse<MemberAdminDetail> search(
      AdminMemberSearchRequest request, PageRequest page) {
    Keywords keywords = Keywords.of(request);
    List<MemberAdminDetail> content =
        toDetails(
            mapper.search(request, keywords.name(), keywords.email(), page.size(), page.offset()),
            true);
    return PageResponse.of(
        content, page, () -> mapper.countSearch(request, keywords.name(), keywords.email()));
  }

  @Transactional(readOnly = true)
  public List<MemberAdminDetail> searchAll(AdminMemberSearchRequest request, int limit) {
    Keywords keywords = Keywords.of(request);
    return toDetails(mapper.search(request, keywords.name(), keywords.email(), limit, 0), false);
  }

  private List<MemberAdminDetail> toDetails(List<Member> members, boolean masked) {
    Map<String, PasswordAttemptLimiter.LockStatus> loginLocks =
        attemptLimiter.loginStatuses(members.stream().map(Member::getEmail).toList());
    return members.stream()
        .map(member -> toDetail(member, null, masked, loginLocks.get(member.getEmail())))
        .toList();
  }

  private record Keywords(String name, String email) {
    static Keywords of(AdminMemberSearchRequest request) {
      String keyword = request.keyword() == null ? "" : request.keyword().strip();
      if (keyword.isEmpty()) {
        return new Keywords(null, null);
      }
      return new Keywords(
          LikeEscaper.escape(keyword), LikeEscaper.escape(EmailNormalizer.normalize(keyword)));
    }
  }

  @Transactional
  public MemberAdminDetail get(Long memberId, Long adminId) {
    Member member = mapper.findById(memberId);
    if (member == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    MemberAdminDetail detail = toDetail(member, activityOf(memberId), false);
    accessLogService.record(adminId, AccessAction.MEMBER_VIEW, memberId, null);
    return detail;
  }

  @Transactional(readOnly = true)
  public MemberAdminDetail getMasked(Long memberId) {
    Member member = mapper.findById(memberId);
    if (member == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return toDetail(member, activityOf(memberId), true);
  }

  @Transactional
  public MemberAdminDetail create(
      AdminMemberCreateRequest request, String passwordHash, Long adminId) {
    LocalDateTime now = now();
    Member member =
        memberService.register(
            request.memberType(),
            request.email(),
            passwordHash,
            request.name(),
            request.phone(),
            request.regionCode(),
            now);
    MemberHistoryChanges changes =
        new MemberHistoryChanges()
            .created("email", member.getEmail())
            .created("name", member.getName())
            .created("phone", member.getPhone())
            .created("regionCode", member.getRegionCode())
            .created("memberType", member.getMemberType())
            .created("gradeCode", member.getGradeCode());
    record(member.getId(), adminId, MemberHistoryAction.CREATE, changes, request.reason(), now);
    return toDetail(member, activityOf(member.getId()), true);
  }

  @Transactional
  public MemberAdminDetail update(Long memberId, AdminMemberUpdateRequest request, Long adminId) {
    request.validate();
    MemberLock target = lockTarget(memberId, adminId);
    if (request.regionCode().isValue()) {
      commonCodeService.requireActive(REGION, request.regionCode().value(), "regionCode");
    }
    if (target.status() == MemberStatus.WITHDRAWN) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    Member member = mapper.findById(memberId);
    String name = request.name().isValue() ? request.name().value() : member.getName();
    String phone = request.phone().isAbsent() ? member.getPhone() : request.phone().value();
    String regionCode =
        request.regionCode().isAbsent() ? member.getRegionCode() : request.regionCode().value();
    MemberHistoryChanges changes =
        new MemberHistoryChanges()
            .track("name", member.getName(), name)
            .track("phone", member.getPhone(), phone)
            .track("regionCode", member.getRegionCode(), regionCode);
    if (!changes.isEmpty()) {
      LocalDateTime now = now();
      mapper.updateProfile(memberId, name, phone, regionCode, now);
      record(memberId, adminId, MemberHistoryAction.UPDATE, changes, request.reason(), now);
    }
    return toDetail(mapper.findById(memberId), activityOf(memberId), true);
  }

  @Transactional
  public MemberAdminDetail suspend(Long memberId, ReasonRequest request, Long adminId) {
    MemberLock target = lockTarget(memberId, adminId);
    if (target.memberType() == MemberType.ADMIN || target.status() != MemberStatus.ACTIVE) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    changeStatus(target, adminId, MemberStatus.SUSPENDED, MemberHistoryAction.SUSPEND, request);
    events.publishEvent(new MemberSuspendedEvent(memberId));
    return toDetail(mapper.findById(memberId), activityOf(memberId), true);
  }

  @Transactional
  public MemberAdminDetail resume(Long memberId, ReasonRequest request, Long adminId) {
    MemberLock target = lockTarget(memberId, adminId);
    if (target.status() != MemberStatus.SUSPENDED) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    changeStatus(target, adminId, MemberStatus.ACTIVE, MemberHistoryAction.RESUME, request);
    return toDetail(mapper.findById(memberId), activityOf(memberId), true);
  }

  @Transactional
  public MemberAdminDetail withdraw(Long memberId, ReasonRequest request, Long adminId) {
    MemberLock target = lockTarget(memberId, adminId);
    if (target.memberType() == MemberType.ADMIN || target.status() == MemberStatus.WITHDRAWN) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    memberService.deidentify(memberId);
    record(
        memberId,
        adminId,
        MemberHistoryAction.WITHDRAW,
        new MemberHistoryChanges().track("status", target.status(), MemberStatus.WITHDRAWN),
        request.reason(),
        now());
    events.publishEvent(new MemberWithdrawnEvent(memberId));
    return toDetail(mapper.findById(memberId), activityOf(memberId), true);
  }

  @Transactional
  public String resetPassword(
      Long memberId, String passwordHash, ReasonRequest request, Long adminId) {
    MemberLock target = lockTarget(memberId, adminId);
    if (target.memberType() == MemberType.ADMIN || target.status() == MemberStatus.WITHDRAWN) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = now();
    mapper.resetPassword(memberId, passwordHash, now.plus(Member.TEMPORARY_PASSWORD_VALIDITY), now);
    historyMapper.insert(
        memberId, adminId, MemberHistoryAction.PASSWORD_RESET, null, request.reason(), now);
    events.publishEvent(new MemberPasswordResetEvent(memberId));
    return mapper.findById(memberId).getEmail();
  }

  @Transactional
  public void dismissPasswordReset(Long memberId, ReasonRequest request, Long adminId) {
    lockTarget(memberId, adminId);
    if (mapper.findById(memberId).getPasswordResetRequestedAt() == null) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    mapper.clearPasswordResetRequested(memberId);
    historyMapper.insert(
        memberId, adminId, MemberHistoryAction.RESET_DISMISS, null, request.reason(), now());
  }

  private MemberLock lockTarget(Long memberId, Long adminId) {
    return memberService.lockMixed(List.of(memberId), List.of(adminId)).stream()
        .filter(lock -> lock.id().equals(memberId))
        .findFirst()
        .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
  }

  private void changeStatus(
      MemberLock target,
      Long adminId,
      MemberStatus after,
      MemberHistoryAction action,
      ReasonRequest request) {
    Long memberId = target.id();
    MemberStatus before = target.status();
    LocalDateTime now = now();
    mapper.updateStatus(memberId, after, now);
    record(
        memberId,
        adminId,
        action,
        new MemberHistoryChanges().track("status", before, after).put("reason", request.reason()),
        request.reason(),
        now);
  }

  @Transactional(readOnly = true)
  public PageResponse<MemberHistoryItem> getHistory(Long memberId, PageRequest page) {
    if (mapper.findStatusById(memberId) == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    List<MemberHistoryItem> content =
        historyMapper.findByMemberId(memberId, page.size(), page.offset()).stream()
            .map(this::toHistoryItem)
            .toList();
    return PageResponse.of(content, page, () -> historyMapper.countByMemberId(memberId));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void recordGradeAssigned(
      Long memberId,
      String beforeGrade,
      String afterGrade,
      LocalDate beforeLockedUntil,
      LocalDate afterLockedUntil,
      String reason,
      Long adminId) {
    MemberHistoryChanges changes =
        new MemberHistoryChanges()
            .changed("gradeCode", beforeGrade, afterGrade)
            .changed("lockedUntil", beforeLockedUntil, afterLockedUntil);
    record(memberId, adminId, MemberHistoryAction.GRADE, changes, reason, now());
  }

  void record(
      Long memberId,
      Long adminId,
      MemberHistoryAction action,
      MemberHistoryChanges changes,
      String reason,
      LocalDateTime createdAt) {
    historyMapper.insert(
        memberId,
        adminId,
        action,
        jsonMapper.writeValueAsString(changes.toMap()),
        reason,
        createdAt);
  }

  private MemberHistoryItem toHistoryItem(MemberHistoryRow row) {
    Map<String, Object> changes =
        row.changes() == null
            ? null
            : jsonMapper.readValue(row.changes(), new TypeReference<Map<String, Object>>() {});
    if (changes != null) {
      maskChange(changes, "name", PersonalDataMasker::maskName);
      maskChange(changes, "email", PersonalDataMasker::maskEmail);
      maskChange(changes, "phone", PersonalDataMasker::maskPhone);
    }
    return new MemberHistoryItem(
        row.id(),
        row.adminId(),
        row.adminName(),
        row.action(),
        changes,
        row.reason(),
        toOffset(row.createdAt()));
  }

  private static void maskChange(
      Map<String, Object> changes, String field, UnaryOperator<String> mask) {
    if (changes.get(field) instanceof Map<?, ?> change) {
      Map<String, Object> masked = new LinkedHashMap<>();
      change.forEach((key, value) -> masked.put((String) key, mask.apply((String) value)));
      changes.put(field, masked);
    }
  }

  private MemberActivity activityOf(Long memberId) {
    return mapper.findActivity(memberId, LocalDate.now(clock)).toActivity();
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }

  private MemberAdminDetail toDetail(Member member, MemberActivity activity, boolean masked) {
    return toDetail(member, activity, masked, attemptLimiter.loginStatus(member.getEmail()));
  }

  private MemberAdminDetail toDetail(
      Member member,
      MemberActivity activity,
      boolean masked,
      PasswordAttemptLimiter.LockStatus loginLock) {
    MemberMe me = memberService.toMemberMe(member);
    if (masked) {
      me =
          new MemberMe(
              me.id(),
              PersonalDataMasker.maskEmail(me.email()),
              PersonalDataMasker.maskName(me.name()),
              PersonalDataMasker.maskPhone(me.phone()),
              me.regionCode(),
              me.regionName(),
              me.memberType(),
              me.status(),
              me.gradeCode(),
              me.gradeName(),
              me.gradeLockedUntil(),
              me.createdAt(),
              me.passwordChangeRequired(),
              me.otpSetupRequired());
    }
    PasswordAttemptLimiter.LockStatus otpLock = attemptLimiter.otpStatus(member.getId());
    return MemberAdminDetail.of(
        me,
        toOffset(member.getWithdrawnAt()),
        toOffset(member.getPasswordResetRequestedAt()),
        toOffset(member.getTermsAgreedAt()),
        toOffset(member.getPrivacyAgreedAt()),
        loginLock.failCount(),
        toOffset(loginLock.lockedUntil()),
        otpLock.failCount(),
        toOffset(otpLock.lockedUntil()),
        activity);
  }

  private static OffsetDateTime toOffset(LocalDateTime value) {
    return value == null ? null : value.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
