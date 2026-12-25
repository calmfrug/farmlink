package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberOtp;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.domain.Totp;
import com.farmlink.member.dto.LoginResult;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.PasswordAttemptLimiter.Kind;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.OptionalLong;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoginAttemptService {

  private final MemberMapper mapper;
  private final MemberService memberService;
  private final PasswordAttemptLimiter limiter;
  private final OtpSecretCipher secretCipher;
  private final Clock clock;

  public LoginAttemptService(
      MemberMapper mapper,
      MemberService memberService,
      PasswordAttemptLimiter limiter,
      OtpSecretCipher secretCipher,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.limiter = limiter;
    this.secretCipher = secretCipher;
    this.clock = clock;
  }

  @Transactional
  public LoginResult settle(Member checked, boolean passwordMatches, String otp) {
    Member member = mapper.findByIdForUpdate(checked.getId());
    if (member.getStatus() == MemberStatus.WITHDRAWN) {
      return new LoginResult.BadCredentials();
    }
    if (!member.getPassword().equals(checked.getPassword())) {
      throw new BusinessException(ErrorCode.CONFLICT_RETRY);
    }
    if (!passwordMatches) {
      return new LoginResult.BadCredentials();
    }
    if (member.getStatus() == MemberStatus.SUSPENDED) {
      return new LoginResult.Suspended();
    }
    LocalDateTime expiresAt = member.getTemporaryPasswordExpiresAt();
    if (expiresAt != null && !LocalDateTime.now(clock).isBefore(expiresAt)) {
      return new LoginResult.PasswordExpired();
    }
    if (member.getMemberType() == MemberType.ADMIN && member.isOtpEnabled()) {
      LoginResult otpResult = checkOtp(member.getId(), otp);
      if (otpResult != null) {
        return otpResult;
      }
    }
    return new LoginResult.LoggedIn(
        memberService.toMemberMe(mapper.findById(member.getId())), member.getCredentialVersion());
  }

  private LoginResult checkOtp(Long memberId, String otp) {
    if (otp == null) {
      return new LoginResult.OtpRequired();
    }
    String subject = String.valueOf(memberId);
    if (limiter.isLocked(Kind.OTP, subject, null)) {
      return new LoginResult.Locked();
    }
    MemberOtp stored = mapper.findOtp(memberId);
    byte[] secret = secretCipher.decrypt(stored.secret());
    OptionalLong step =
        Totp.matchingStep(secret, otp, clock.instant().getEpochSecond(), stored.lastStep());
    if (!limiter.record(Kind.OTP, subject, null, step.isPresent())) {
      return new LoginResult.Locked();
    }
    if (step.isEmpty()) {
      return new LoginResult.OtpInvalid();
    }
    mapper.updateOtpLastStep(memberId, step.getAsLong());
    if (secretCipher.needsReencrypt(stored.secret())) {
      mapper.updateOtpSecret(memberId, secretCipher.encrypt(secret));
    }
    return null;
  }
}
