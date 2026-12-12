package com.farmlink.member.domain;

import java.security.SecureRandom;

public final class TemporaryPasswordGenerator {

  private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
  private static final int LENGTH = 12;
  private static final SecureRandom RANDOM = new SecureRandom();

  private TemporaryPasswordGenerator() {}

  public static String generate() {
    String candidate;
    do {
      candidate = randomString();
    } while (!hasLetterAndDigit(candidate));
    return candidate;
  }

  private static String randomString() {
    StringBuilder builder = new StringBuilder(LENGTH);
    for (int i = 0; i < LENGTH; i++) {
      builder.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
    }
    return builder.toString();
  }

  private static boolean hasLetterAndDigit(String value) {
    return value.chars().anyMatch(Character::isLowerCase)
        && value.chars().anyMatch(Character::isDigit);
  }
}
