package com.farmlink.member.service;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.common.privacy.PersonalDataMasker;
import com.farmlink.common.sql.LockedRows;
import com.farmlink.member.AdminOtpProperties;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberGrade;
import com.farmlink.member.domain.MemberGradeLock;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStats;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.domain.MemberWithdrawnEvent;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.dto.MemberProfile;
import com.farmlink.member.dto.PasswordResetRequest;
import com.farmlink.member.dto.SignupRequest;
import com.farmlink.member.dto.UpdateMemberRequest;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberService {

  private static final String REGION = "REGION";
  private static final String DUPLICATE_EMAIL = "이미 가입된 이메일입니다.";
  private static final int PURGE_RETENTION_DAYS = 30;

  private final MemberMapper mapper;
  private final MemberHistoryMapper historyMapper;
  private final CommonCodeService commonCodeService;
  private final Clock clock;
  private final List<WithdrawalGuard> withdrawalGuards;
  private final ApplicationEventPublisher events;
  private final AdminOtpProperties otpProperties;

  public MemberService(
      MemberMapper mapper,
      MemberHistoryMapper historyMapper,
      CommonCodeService commonCodeService,
      Clock clock,
      List<WithdrawalGuard> withdrawalGuards,
      ApplicationEventPublisher events,
      AdminOtpProperties otpProperties) {
    this.mapper = mapper;
    this.historyMapper = historyMapper;
    this.commonCodeService = commonCodeService;
    this.clock = clock;
    this.withdrawalGuards = List.copyOf(withdrawalGuards);
    this.events = events;
    this.otpProperties = otpProperties;
  }

  @Transactional(readOnly = true)
  public void precheckRegistration(String email, String regionCode) {
    requireRegistrable(email, regionCode);
  }

  @Transactional
  public MemberMe signup(SignupRequest request, String passwordHash) {
    requireRegistrable(request.email(), request.regionCode());
    LocalDateTime now = now();
    Member member =
        Member.create(
            MemberType.USER,
            request.email(),
            passwordHash,
            request.name(),
            request.phone(),
            request.regionCode(),
            now);
    member.agreeToTermsAndPrivacy(now);
    return toMemberMe(insert(member));
  }

  @Transactional
  Member register(
      MemberType memberType,
      String email,
      String passwordHash,
      String name,
      String phone,
      String regionCode,
      LocalDateTime now) {
    requireRegistrable(email, regionCode);
    Member member = Member.create(memberType, email, passwordHash, name, phone, regionCode, now);
    member.requirePasswordChange();
    return insert(member);
  }

  private void requireRegistrable(String email, String regionCode) {
    if (regionCode != null) {
      commonCodeService.requireActive(REGION, regionCode, "regionCode");
    }
    if (mapper.existsByEmail(email)) {
      throw duplicateEmail();
    }
  }

  private Member insert(Member member) {
    try {
      mapper.insert(member);
    } catch (DuplicateKeyException e) {
      throw duplicateEmail();
    }
    return mapper.findById(member.getId());
  }

  @Transactional(readOnly = true)
  public MemberMe getMe(Long memberId) {
    Member member = mapper.findById(memberId);
    if (member == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return toMemberMe(member);
  }

  @Transactional(readOnly = true)
  public MemberProfile getProfile(Long targetId) {
    Member member = mapper.findById(targetId);
    if (member == null || member.getMemberType() == MemberType.ADMIN) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    MemberStats stats = mapper.findStats(targetId, LocalDate.now(clock));
    return new MemberProfile(
        member.getId(),
        PersonalDataMasker.maskName(member.getName()),
        member.getGradeCode(),
        member.getGradeName(),
        stats.avgRating(),
        stats.reviewCount(),
        stats.completedCount(),
        stats.noShowCount90d());
  }

  @Transactional
  public MemberMe updateMe(Long memberId, UpdateMemberRequest request) {
    request.validate();
    if (request.regionCode().isValue()) {
      commonCodeService.requireActive(REGION, request.regionCode().value(), "regionCode");
    }
    Member member = lockActive(memberId);
    String name = request.name().isValue() ? request.name().value() : member.getName();
    String phone = request.phone().isAbsent() ? member.getPhone() : request.phone().value();
    String regionCode =
        request.regionCode().isAbsent() ? member.getRegionCode() : request.regionCode().value();
    boolean changed =
        !Objects.equals(name, member.getName())
            || !Objects.equals(phone, member.getPhone())
            || !Objects.equals(regionCode, member.getRegionCode());
    if (changed) {
      mapper.updateProfile(memberId, name, phone, regionCode, now());
    }
    return toMemberMe(mapper.findById(memberId));
  }

  @Transactional(readOnly = true)
  public String getActivePasswordHash(Long memberId) {
    return requireActive(mapper.findPasswordById(memberId)).getPassword();
  }

  @Transactional
  public int changePassword(Long memberId, String checkedHash, String newHash) {
    Member locked = lockActive(memberId);
    requireSamePassword(locked, checkedHash);
    mapper.updatePassword(memberId, newHash, now());
    return locked.getCredentialVersion() + 1;
  }

  @Transactional
  public void withdraw(Long memberId, String checkedHash) {
    requireSamePassword(lockActive(memberId), checkedHash);
    deidentify(memberId);
    events.publishEvent(new MemberWithdrawnEvent(memberId));
  }

  private static void requireSamePassword(Member locked, String checkedHash) {
    if (!locked.getPassword().equals(checkedHash)) {
      throw new BusinessException(ErrorCode.CONFLICT_RETRY);
    }
  }

  @Transactional
  public void requestPasswordReset(PasswordResetRequest request) {
    Long id = mapper.findIdByEmail(request.email());
    if (id == null) {
      return;
    }
    MemberLock lock = mapper.lockRowForUpdate(id);
    if (lock.memberType() == MemberType.USER && lock.status() != MemberStatus.WITHDRAWN) {
      mapper.requestPasswordReset(id, now());
    }
  }

  void deidentify(Long memberId) {
    withdrawalGuards.forEach(guard -> guard.check(memberId));
    mapper.withdraw(memberId, Member.withdrawnEmail(memberId), Member.WITHDRAWN_NAME, now());
    historyMapper.anonymizeByMemberId(memberId);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void lockForShare(Collection<Long> ids) {
    if (ids.isEmpty()) {
      return;
    }
    mapper.lockRowsForShareOrderById(new TreeSet<>(ids));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<MemberLock> lockForShare(Collection<Long> ids, Long activeId) {
    List<MemberLock> locks = lockMixed(List.of(), ids);
    boolean active =
        locks.stream().anyMatch(l -> l.id().equals(activeId) && l.status() == MemberStatus.ACTIVE);
    if (!active) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    return locks;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<MemberGradeLock> lockForUpdate(Collection<Long> ids) {
    return mapper.lockGradeRowsForUpdate(ids);
  }

  @Transactional(readOnly = true)
  public List<MemberGrade> findGrades(Collection<Long> ids) {
    return mapper.findGradesByIds(ids);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<MemberLock> lockMixed(Collection<Long> updateIds, Collection<Long> shareIds) {
    Set<Long> ids = new TreeSet<>(updateIds);
    ids.addAll(shareIds);
    List<MemberLock> locks = new ArrayList<>();
    for (Long id : ids) {
      MemberLock lock =
          updateIds.contains(id) ? mapper.lockRowForUpdate(id) : mapper.lockRowForShare(id);
      if (lock != null) {
        locks.add(lock);
      }
    }
    return locks;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public List<MemberLock> lockMixedInRuns(Collection<Long> updateIds, Collection<Long> shareIds) {
    Set<Long> updates = new HashSet<>(updateIds);
    Set<Long> ids = new TreeSet<>(updateIds);
    ids.addAll(shareIds);
    List<MemberLock> locks = new ArrayList<>();
    List<Long> run = new ArrayList<>();
    for (Long id : ids) {
      if (!run.isEmpty() && updates.contains(run.getLast()) != updates.contains(id)) {
        locks.addAll(lockRun(run, updates));
        run = new ArrayList<>();
      }
      run.add(id);
    }
    if (!run.isEmpty()) {
      locks.addAll(lockRun(run, updates));
    }
    return locks;
  }

  private List<MemberLock> lockRun(List<Long> run, Set<Long> updates) {
    return updates.contains(run.getFirst())
        ? mapper.lockRowsForUpdateOrderById(run)
        : mapper.lockRowsForShareOrderById(run);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void changeGrade(Long memberId, String gradeCode, LocalDate lockedUntil) {
    mapper.updateGrade(memberId, gradeCode, lockedUntil, now());
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void changeGrades(Collection<Long> ids, String gradeCode) {
    if (ids.isEmpty()) {
      return;
    }
    Set<Long> sortedIds = new TreeSet<>(ids);
    mapper.lockGradeRowsForUpdate(sortedIds);
    int updated = mapper.updateGradeLocked(sortedIds, gradeCode, now());
    LockedRows.requireAll(sortedIds, updated);
  }

  @Transactional(readOnly = true)
  public List<Long> findPurgeTargets(LocalDate targetDate) {
    return mapper.findPurgeTargets(purgeCutoff(targetDate));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public boolean lockForPurge(Long memberId, LocalDate targetDate) {
    return mapper.lockForPurge(memberId, purgeCutoff(targetDate)) != null;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void markPurged(Long memberId) {
    mapper.markPurged(memberId, now());
  }

  private static LocalDateTime purgeCutoff(LocalDate targetDate) {
    return targetDate.minusDays(PURGE_RETENTION_DAYS - 1).atStartOfDay();
  }

  private Member lockActive(Long memberId) {
    return requireActive(mapper.findByIdForUpdate(memberId));
  }

  private static Member requireActive(Member member) {
    if (member == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (member.getStatus() != MemberStatus.ACTIVE) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    return member;
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }

  MemberMe toMemberMe(Member member) {
    return new MemberMe(
        member.getId(),
        member.getEmail(),
        member.getName(),
        member.getPhone(),
        member.getRegionCode(),
        member.getRegionName(),
        member.getMemberType(),
        member.getStatus(),
        member.getGradeCode(),
        member.getGradeName(),
        member.getGradeLockedUntil(),
        member.getCreatedAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime(),
        member.isPasswordChangeRequired(),
        member.isOtpSetupRequired(otpProperties.otpRequired()));
  }

  private static BusinessException duplicateEmail() {
    return new BusinessException(
        ErrorCode.DUPLICATE, DUPLICATE_EMAIL, List.of(new FieldError("email", DUPLICATE_EMAIL)));
  }
}
