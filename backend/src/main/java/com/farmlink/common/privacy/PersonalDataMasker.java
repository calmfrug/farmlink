package com.farmlink.common.privacy;

import java.util.Arrays;
import java.util.regex.Pattern;

public final class PersonalDataMasker {

  public static final String WITHDRAWN_NAME = "탈퇴회원";

  private static final String STREET = "[가-힣0-9]{1,20}(?:로|길|리|동)\\s?(?:산\\s?)?\\d+(?:-\\d+)?";
  private static final String STREET_TAIL = "(?:번길\\s?\\d+(?:-\\d+)?)?(?:번지)?";
  private static final String NOT_QUANTITY =
      "(?![0-9]|[-,.~]\\d|번(?!길|지)|[명일시분개원만천회년월주평]|그루|박스|상자|kg|km|m|%)";
  private static final Pattern STREET_NUMBER = Pattern.compile(STREET + STREET_TAIL + NOT_QUANTITY);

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

  public static String maskAddress(String regionName, String address) {
    if (address == null) {
      return null;
    }
    return Arrays.stream(address.strip().split("\\s+"))
        .limit(2)
        .filter(word -> DistrictNames.contains(regionName, word))
        .findFirst()
        .map(district -> regionName + " " + district)
        .orElse(regionName);
  }

  public static String maskText(String text, String... names) {
    if (text == null) {
      return null;
    }
    String masked = STREET_NUMBER.matcher(text).replaceAll("***");
    for (String name : names) {
      masked = masked.replace(name, maskName(name));
    }
    return masked;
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
