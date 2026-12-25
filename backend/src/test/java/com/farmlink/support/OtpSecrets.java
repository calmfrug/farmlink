package com.farmlink.support;

import com.farmlink.common.privacy.PhoneCipher;
import com.farmlink.member.service.OtpSecretCipher;
import java.util.Base64;

public final class OtpSecrets {

  private static final String KEY_1 = Base64.getEncoder().encodeToString(new byte[32]);
  private static final String KEY_2 =
      Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());

  private OtpSecrets() {}

  public static OtpSecretCipher cipher() {
    return cipher(1);
  }

  public static OtpSecretCipher cipher(int activeKeyVersion) {
    return new OtpSecretCipher(new PhoneCipher("1=" + KEY_1 + ",2=" + KEY_2, activeKeyVersion));
  }
}
