package com.farmlink.common.privacy;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

public final class PersonalDataMasker {

  public static final String WITHDRAWN_NAME = "탈퇴회원";

  private static final String NUMBER = "\\d{1,5}(?:[-~]\\d{1,5}){0,3}";
  private static final String UNIT = "[명인일달박시분개원만천회년월주평층톤팀조종차세줄대]|그루|박스|상자|킬로|키로|미터|%|(?i:kg|km|m)";
  private static final String NOT_QUANTITY = "(?![0-9]|[-~:/.]\\d|,\\d{3}|" + UNIT + ")";

  private static final String STREET_NUMBER =
      "(?:로|길|리|동|읍|면)\\s{0,2}(?:산\\s?)?"
          + NUMBER
          + "(?:[가-힣]?길\\s?"
          + NUMBER
          + ")?(?:번지)?"
          + NOT_QUANTITY;
  private static final String LOT_NUMBER = NUMBER + "번지";

  public static final String HIDDEN_NUMBER_IN_SQL = STREET_NUMBER + "|" + LOT_NUMBER;

  private static final Pattern HIDDEN_NUMBER =
      Pattern.compile("[가-힣0-9]{1,20}" + STREET_NUMBER + "|" + LOT_NUMBER);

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
    String masked = HIDDEN_NUMBER.matcher(text).replaceAll("***");
    List<String> longestFirst =
        Arrays.stream(names)
            .filter(name -> name != null && !name.isEmpty())
            .sorted(Comparator.comparingInt(String::length).reversed())
            .toList();
    for (String name : longestFirst) {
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
