package com.farmlink.common.privacy;

public final class PersonalDataMasker {

  public static final String WITHDRAWN_NAME = "탈퇴회원";

  private PersonalDataMasker() {}

  public static String maskName(String name) {
    if (name == null || WITHDRAWN_NAME.equals(name)) {
      return name;
    }
    int[] codePoints = name.codePoints().toArray();
    if (codePoints.length == 0) {
      return name;
    }
    if (codePoints.length == 1) {
      return "*";
    }
    if (codePoints.length == 2) {
      return new String(Character.toChars(codePoints[0])) + "*";
    }
    StringBuilder masked = new StringBuilder();
    masked.appendCodePoint(codePoints[0]);
    for (int i = 1; i < codePoints.length - 1; i++) {
      masked.append('*');
    }
    masked.appendCodePoint(codePoints[codePoints.length - 1]);
    return masked.toString();
  }

  public static String maskEmail(String email) {
    if (email == null) {
      return null;
    }
    int at = email.lastIndexOf('@');
    if (at < 0) {
      return maskLocalPart(email);
    }
    return maskLocalPart(email.substring(0, at)) + email.substring(at);
  }

  public static String maskPhone(String phone) {
    if (phone == null) {
      return null;
    }
    int digits = 0;
    for (int i = 0; i < phone.length(); i++) {
      if (Character.isDigit(phone.charAt(i))) {
        digits++;
      }
    }
    int maskCount = Math.max(0, digits - 4);
    int seen = 0;
    StringBuilder masked = new StringBuilder();
    for (int i = 0; i < phone.length(); i++) {
      char c = phone.charAt(i);
      if (Character.isDigit(c)) {
        masked.append(seen < maskCount ? '*' : c);
        seen++;
      } else {
        masked.append(c);
      }
    }
    return masked.toString();
  }

  private static String maskLocalPart(String local) {
    int[] codePoints = local.codePoints().toArray();
    int keep = codePoints.length <= 2 ? Math.min(1, codePoints.length) : 2;
    StringBuilder masked = new StringBuilder();
    for (int i = 0; i < keep; i++) {
      masked.appendCodePoint(codePoints[i]);
    }
    return masked + "***";
  }
}
