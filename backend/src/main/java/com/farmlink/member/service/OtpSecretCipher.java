package com.farmlink.member.service;

import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.member.domain.Totp;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.stereotype.Component;

@Component
public class OtpSecretCipher {

  private final PhoneCipher cipher;

  public OtpSecretCipher(PhoneCipher cipher) {
    this.cipher = cipher;
  }

  public byte[] encrypt(byte[] secret) {
    return cipher
        .encrypt(Base64.getEncoder().encodeToString(secret))
        .getBytes(StandardCharsets.US_ASCII);
  }

  public byte[] decrypt(byte[] stored) {
    if (isPlain(stored)) {
      return stored;
    }
    return Base64.getDecoder().decode(cipher.decrypt(text(stored)));
  }

  public boolean needsReencrypt(byte[] stored) {
    return isPlain(stored) || !text(stored).startsWith(cipher.activePrefix());
  }

  private static boolean isPlain(byte[] stored) {
    return stored.length == Totp.SECRET_BYTES;
  }

  private static String text(byte[] stored) {
    return new String(stored, StandardCharsets.US_ASCII);
  }
}
