package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaMethodCall;
import java.util.Map;
import java.util.Optional;

enum LockTable {
  REPORT,
  JOB_POST,
  MEMBER,
  JOB_APPLICATION,
  WORK_SCHEDULE,
  ATTENDANCE_DISPUTE,
  SETTLEMENT,
  SEEKER_POST,
  JOB_OFFER,
  MEMBER_BLOCK,
  COMMON_CODE;

  private static final Map<String, LockTable> BY_OWNER =
      Map.ofEntries(
          Map.entry("ReportMapper", REPORT),
          Map.entry("JobMapper", JOB_POST),
          Map.entry("JobService", JOB_POST),
          Map.entry("MemberMapper", MEMBER),
          Map.entry("MemberService", MEMBER),
          Map.entry("ApplicationMapper", JOB_APPLICATION),
          Map.entry("SettlementMapper", SETTLEMENT),
          Map.entry("SeekerPostMapper", SEEKER_POST),
          Map.entry("SeekerPostService", SEEKER_POST),
          Map.entry("JobOfferMapper", JOB_OFFER),
          Map.entry("BlockMapper", MEMBER_BLOCK),
          Map.entry("CommonCodeMapper", COMMON_CODE));

  private static final Map<String, LockTable> BY_METHOD =
      Map.of(
          "ApplicationService.getParties", JOB_APPLICATION,
          "MemberBlockPolicy.isBlocked", MEMBER_BLOCK,
          "ApplicationMapper.lockPendingScheduleIds", WORK_SCHEDULE,
          "ApplicationMapper.lockPendingSchedulesForUpdate", WORK_SCHEDULE,
          "ApplicationMapper.findPendingSchedulesForUpdate", WORK_SCHEDULE,
          "ApplicationMapper.findScheduleByIdForUpdate", WORK_SCHEDULE,
          "ApplicationMapper.findDisputeStatusForUpdate", ATTENDANCE_DISPUTE,
          "SettlementMapper.findSourceForShare", JOB_APPLICATION);

  static Optional<LockTable> of(JavaMethodCall call) {
    return of(call.getTargetOwner().getSimpleName(), call.getName());
  }

  static boolean isNamedLock(JavaMethodCall call) {
    return BY_METHOD.containsKey(call.getTargetOwner().getSimpleName() + "." + call.getName());
  }

  static Optional<LockTable> of(String owner, String method) {
    return Optional.ofNullable(BY_METHOD.getOrDefault(owner + "." + method, BY_OWNER.get(owner)));
  }

  boolean mayFollow(LockTable earlier) {
    if (this == earlier) {
      return true;
    }
    if (this == COMMON_CODE || earlier == COMMON_CODE) {
      return false;
    }
    if (this == MEMBER_BLOCK) {
      return true;
    }
    if (earlier == MEMBER_BLOCK) {
      return compareTo(MEMBER) > 0;
    }
    return compareTo(earlier) > 0;
  }
}
