package com.farmlink.member.domain;

import java.util.Locale;
import java.util.Set;

public final class TotpCodes {

  private TotpCodes() {}

  public static String at(byte[] secret, long epochSecond) {
    return Totp.code(secret, Math.floorDiv(epochSecond, 30));
  }

  public static String wrong(byte[] secret, long epochSecond) {
    long step = Math.floorDiv(epochSecond, 30);
    Set<String> valid =
        Set.of(Totp.code(secret, step - 1), Totp.code(secret, step), Totp.code(secret, step + 1));
    int candidate = 0;
    while (valid.contains(String.format(Locale.ROOT, "%06d", candidate))) {
      candidate++;
    }
    return String.format(Locale.ROOT, "%06d", candidate);
  }
}
