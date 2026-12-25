package com.farmlink.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberOtp;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.domain.Totp;
import com.farmlink.member.domain.TotpCodes;
import com.farmlink.member.dto.OtpSetup;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.support.OtpSecrets;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MemberOtpServiceTest {

  private static final long ID = 7L;
  private static final String EMAIL = "admin@farm.com";
  private static final Instant INSTANT = Instant.parse("2030-01-02T03:04:05Z");
  private static final Clock FIXED = Clock.fixed(INSTANT, ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 12, 4, 5);
  private static final byte[] SECRET = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final OtpSecretCipher cipher = OtpSecrets.cipher();
  private final MemberOtpService service = new MemberOtpService(mapper, cipher, FIXED);

  @BeforeEach
  void lockActiveAdmin() {
    when(mapper.lockRowForUpdate(ID))
        .thenReturn(new MemberLock(ID, MemberType.ADMIN, MemberStatus.ACTIVE));
  }

  @Test
  @DisplayName("[MEM-13] 잠근 행이 ACTIVE가 아니면 등록 시작과 확인이 409 INVALID_STATE이고 비밀값을 쓰지 않는다")
  void inactiveAdminCannotRegister() {
    when(mapper.lockRowForUpdate(ID))
        .thenReturn(new MemberLock(ID, MemberType.ADMIN, MemberStatus.SUSPENDED));
    when(mapper.findOtp(ID)).thenReturn(new MemberOtp(ID, EMAIL, null, SECRET, null));

    assertThatThrownBy(() -> service.begin(ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    assertThatThrownBy(() -> service.confirm(ID, TotpCodes.at(SECRET, INSTANT.getEpochSecond())))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    verify(mapper, never()).updateOtpPendingSecret(anyLong(), any(), any());
    verify(mapper, never()).confirmOtp(anyLong(), anyLong(), any());
  }

  @Test
  @DisplayName("[MEM-13] 등록을 시작하면 행을 잠그고 20바이트 비밀값을 고정 시계 시각과 함께 쓰고 그 설정 키를 준다")
  void beginCreatesPendingSecret() {
    when(mapper.findOtp(ID)).thenReturn(new MemberOtp(ID, EMAIL, null, null, null));

    OtpSetup setup = service.begin(ID);

    ArgumentCaptor<byte[]> secret = ArgumentCaptor.forClass(byte[].class);
    verify(mapper).lockRowForUpdate(ID);
    verify(mapper).updateOtpPendingSecret(eq(ID), secret.capture(), eq(NOW));
    byte[] plain = cipher.decrypt(secret.getValue());
    assertThat(plain).hasSize(Totp.SECRET_BYTES).isNotEqualTo(secret.getValue());
    assertThat(setup.secret()).isEqualTo(Totp.base32(plain));
    assertThat(setup.otpauthUri()).isEqualTo(Totp.otpauthUri(EMAIL, plain));
  }

  @Test
  @DisplayName("[MEM-13] 등록 중 비밀값이 있어도 새 비밀값으로 덮어쓰고 새 설정 키를 준다")
  void beginReplacesPendingSecret() {
    when(mapper.findOtp(ID)).thenReturn(new MemberOtp(ID, EMAIL, null, SECRET, null));

    OtpSetup setup = service.begin(ID);

    ArgumentCaptor<byte[]> secret = ArgumentCaptor.forClass(byte[].class);
    verify(mapper).updateOtpPendingSecret(eq(ID), secret.capture(), eq(NOW));
    byte[] plain = cipher.decrypt(secret.getValue());
    assertThat(plain).isNotEqualTo(SECRET).hasSize(Totp.SECRET_BYTES);
    assertThat(setup.secret()).isEqualTo(Totp.base32(plain));
  }

  @Test
  @DisplayName("[MEM-13] 이미 등록한 관리자가 등록을 시작하거나 확인하면 409 INVALID_STATE다")
  void alreadyRegistered() {
    when(mapper.findOtp(ID)).thenReturn(new MemberOtp(ID, EMAIL, SECRET, SECRET, null));

    assertThatThrownBy(() -> service.begin(ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    assertThatThrownBy(() -> service.confirm(ID, TotpCodes.at(SECRET, INSTANT.getEpochSecond())))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    verify(mapper, never()).confirmOtp(any(), anyLong(), any());
  }

  @Test
  @DisplayName("[MEM-13] 고정 시계의 지금 간격 번호로 확인하면 그 간격과 고정 시계 시각으로 등록을 확정한다")
  void confirmWithCurrentCode() {
    when(mapper.findOtp(ID)).thenReturn(new MemberOtp(ID, EMAIL, null, SECRET, null));

    service.confirm(ID, TotpCodes.at(SECRET, INSTANT.getEpochSecond()));

    verify(mapper).lockRowForUpdate(ID);
    verify(mapper).confirmOtp(ID, INSTANT.getEpochSecond() / 30, NOW);
  }

  @Test
  @DisplayName("[MEM-13] 옛 키로 암호화한 등록 중 비밀값을 확인하면 지금 키로 다시 써서 등록하고, 지금 키의 비밀값은 다시 쓰지 않는다")
  void confirmReencryptsSecretOfOldKey() {
    String code = TotpCodes.at(SECRET, INSTANT.getEpochSecond());
    when(mapper.findOtp(ID))
        .thenReturn(new MemberOtp(ID, EMAIL, null, cipher.encrypt(SECRET), null));
    service.confirm(ID, code);
    verify(mapper, never()).updateOtpSecret(any(), any());

    when(mapper.findOtp(ID))
        .thenReturn(new MemberOtp(ID, EMAIL, null, OtpSecrets.cipher(2).encrypt(SECRET), null));
    service.confirm(ID, code);

    ArgumentCaptor<byte[]> written = ArgumentCaptor.forClass(byte[].class);
    verify(mapper).updateOtpSecret(eq(ID), written.capture());
    assertThat(cipher.needsReencrypt(written.getValue())).isFalse();
    assertThat(cipher.decrypt(written.getValue())).isEqualTo(SECRET);
  }

  @Test
  @DisplayName("[MEM-13] 틀린 번호로 확인하면 400 INVALID_INPUT(field code)이고 등록하지 않는다")
  void confirmWithWrongCode() {
    when(mapper.findOtp(ID)).thenReturn(new MemberOtp(ID, EMAIL, null, SECRET, null));

    assertThatThrownBy(() -> service.confirm(ID, TotpCodes.wrong(SECRET, INSTANT.getEpochSecond())))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_INPUT);
              assertThat(e.fieldErrors()).extracting("field").containsExactly("code");
            });
    verify(mapper, never()).confirmOtp(any(), anyLong(), any());
  }

  @Test
  @DisplayName("[MEM-13] 등록을 시작하지 않고 확인하면 409 INVALID_STATE다")
  void confirmWithoutBegin() {
    when(mapper.findOtp(ID)).thenReturn(new MemberOtp(ID, EMAIL, null, null, null));

    assertThatThrownBy(() -> service.confirm(ID, "123456"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }
}
