package com.farmlink.member.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberOtp;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.Totp;
import com.farmlink.member.dto.OtpSetup;
import com.farmlink.member.mapper.MemberMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.OptionalLong;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberOtpService {

  private static final String ALREADY_ENABLED = "이미 인증 앱을 등록했습니다.";
  private static final String NOT_STARTED = "인증 앱 등록을 시작하지 않았습니다. 화면을 새로 열어 다시 시작하세요.";
  private static final String WRONG_CODE = "인증번호가 맞지 않습니다. 인증 앱의 현재 번호를 입력하세요.";

  private final MemberMapper mapper;
  private final OtpSecretCipher secretCipher;
  private final Clock clock;

  public MemberOtpService(MemberMapper mapper, OtpSecretCipher secretCipher, Clock clock) {
    this.mapper = mapper;
    this.secretCipher = secretCipher;
    this.clock = clock;
  }

  @Transactional
  public OtpSetup begin(Long memberId) {
    MemberOtp otp = lockedOtp(memberId);
    byte[] secret = Totp.newSecret();
    mapper.updateOtpPendingSecret(memberId, secretCipher.encrypt(secret), now());
    return new OtpSetup(Totp.base32(secret), Totp.otpauthUri(otp.email(), secret));
  }

  @Transactional
  public void confirm(Long memberId, String code) {
    MemberOtp otp = lockedOtp(memberId);
    if (otp.pendingSecret() == null) {
      throw new BusinessException(ErrorCode.INVALID_STATE, NOT_STARTED);
    }
    byte[] secret = secretCipher.decrypt(otp.pendingSecret());
    OptionalLong step = Totp.matchingStep(secret, code, clock.instant().getEpochSecond(), null);
    if (step.isEmpty()) {
      throw new BusinessException(
          ErrorCode.INVALID_INPUT, WRONG_CODE, List.of(new FieldError("code", WRONG_CODE)));
    }
    mapper.confirmOtp(memberId, step.getAsLong(), now());
    if (secretCipher.needsReencrypt(otp.pendingSecret())) {
      mapper.updateOtpSecret(memberId, secretCipher.encrypt(secret));
    }
  }

  private MemberOtp lockedOtp(Long memberId) {
    MemberLock lock = mapper.lockRowForUpdate(memberId);
    if (lock == null || lock.status() != MemberStatus.ACTIVE) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    MemberOtp otp = mapper.findOtp(memberId);
    if (otp.secret() != null) {
      throw new BusinessException(ErrorCode.INVALID_STATE, ALREADY_ENABLED);
    }
    return otp;
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }
}
