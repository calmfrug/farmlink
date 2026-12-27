package com.farmlink.member.mapper;

import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberActivityRow;
import com.farmlink.member.domain.MemberGrade;
import com.farmlink.member.domain.MemberGradeLock;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberOtp;
import com.farmlink.member.domain.MemberStats;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.domain.StoredPhone;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface MemberMapper {

  boolean existsByEmail(@Param("email") String email);

  boolean existsByMemberType(@Param("memberType") MemberType memberType);

  boolean existsUserWithEmailDomain(@Param("domain") String domain);

  void insert(Member member);

  Member findById(@Param("id") Long id);

  Member findPasswordById(@Param("id") Long id);

  Member findByIdForUpdate(@Param("id") Long id);

  MemberLock lockRowForUpdate(@Param("id") Long id);

  MemberOtp findOtp(@Param("id") Long id);

  void updateOtpPendingSecret(
      @Param("id") Long id,
      @Param("secret") byte[] secret,
      @Param("updatedAt") LocalDateTime updatedAt);

  void confirmOtp(
      @Param("id") Long id, @Param("step") long step, @Param("updatedAt") LocalDateTime updatedAt);

  void updateOtpLastStep(@Param("id") Long id, @Param("step") long step);

  void updateOtpSecret(@Param("id") Long id, @Param("secret") byte[] secret);

  List<MemberLock> lockRowsForUpdateOrderById(@Param("ids") Collection<Long> ids);

  MemberLock lockRowForShare(@Param("id") Long id);

  List<MemberLock> lockRowsForShareOrderById(@Param("ids") Collection<Long> ids);

  List<MemberGradeLock> lockGradeRowsForUpdate(@Param("ids") Collection<Long> ids);

  List<MemberGrade> findGradesByIds(@Param("ids") Collection<Long> ids);

  void updateProfile(
      @Param("id") Long id,
      @Param("name") String name,
      @Param("phone") String phone,
      @Param("regionCode") String regionCode,
      @Param("updatedAt") LocalDateTime updatedAt);

  void updatePassword(
      @Param("id") Long id,
      @Param("password") String password,
      @Param("updatedAt") LocalDateTime updatedAt);

  void resetPassword(
      @Param("id") Long id,
      @Param("password") String password,
      @Param("expiresAt") LocalDateTime expiresAt,
      @Param("updatedAt") LocalDateTime updatedAt);

  void updateStatus(
      @Param("id") Long id,
      @Param("status") MemberStatus status,
      @Param("updatedAt") LocalDateTime updatedAt);

  void updateGrade(
      @Param("id") Long id,
      @Param("gradeCode") String gradeCode,
      @Param("lockedUntil") LocalDate lockedUntil,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateGradeLocked(
      @Param("ids") Collection<Long> ids,
      @Param("gradeCode") String gradeCode,
      @Param("updatedAt") LocalDateTime updatedAt);

  void withdraw(
      @Param("id") Long id,
      @Param("email") String email,
      @Param("name") String name,
      @Param("withdrawnAt") LocalDateTime withdrawnAt);

  Long findIdByEmail(@Param("email") String email);

  void requestPasswordReset(@Param("id") Long id, @Param("requestedAt") LocalDateTime requestedAt);

  void clearPasswordResetRequested(@Param("id") Long id);

  Member findByEmail(@Param("email") String email);

  MemberStatus findStatusById(@Param("id") Long id);

  boolean existsActiveWithCredentialVersion(
      @Param("id") Long id, @Param("credentialVersion") int credentialVersion);

  MemberStats findStats(@Param("memberId") Long memberId, @Param("today") LocalDate today);

  MemberActivityRow findActivity(@Param("memberId") Long memberId, @Param("today") LocalDate today);

  List<Member> search(
      @Param("condition") AdminMemberSearchRequest condition,
      @Param("nameKeyword") String nameKeyword,
      @Param("emailKeyword") String emailKeyword,
      @Param("limit") int limit,
      @Param("offset") long offset);

  long countSearch(
      @Param("condition") AdminMemberSearchRequest condition,
      @Param("nameKeyword") String nameKeyword,
      @Param("emailKeyword") String emailKeyword);

  List<StoredPhone> findPhoneReencryptTargets(
      @Param("lastId") long lastId,
      @Param("activePrefix") String activePrefix,
      @Param("limit") int limit);

  int reencryptPhone(
      @Param("id") Long id,
      @Param("newPhone") String newPhone,
      @Param("storedPhone") String storedPhone);

  List<Long> findPurgeTargets(@Param("before") LocalDateTime before);

  Long lockForPurge(@Param("memberId") Long memberId, @Param("before") LocalDateTime before);

  void markPurged(@Param("id") Long id, @Param("now") LocalDateTime now);
}
