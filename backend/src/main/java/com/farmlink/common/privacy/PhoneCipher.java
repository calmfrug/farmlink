package com.farmlink.common.privacy;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public class PhoneCipher {

  private static final Pattern KEY_ENTRY = Pattern.compile("^(\\d+)=(.*)$");
  private static final Pattern STORED = Pattern.compile("^v(\\d+):(.+)$");
  private static final int KEY_BYTES = 32;
  private static final int IV_BYTES = 12;
  private static final int TAG_BITS = 128;
  private static final int TAG_BYTES = TAG_BITS / 8;

  private final Map<Integer, SecretKeySpec> keys;
  private final int activeKeyVersion;
  private final SecureRandom random = new SecureRandom();

  public PhoneCipher(String keys, int activeKeyVersion) {
    if (keys == null || keys.isBlank()) {
      throw new IllegalStateException("암호화 키가 설정되지 않았습니다.");
    }
    Map<Integer, SecretKeySpec> parsed = new HashMap<>();
    for (String raw : keys.split(",", -1)) {
      String entry = raw.trim();
      Matcher matcher = KEY_ENTRY.matcher(entry);
      if (!matcher.matches()) {
        throw new IllegalStateException("암호화 키 형식이 올바르지 않습니다.");
      }
      int version;
      try {
        version = Integer.parseInt(matcher.group(1));
      } catch (NumberFormatException e) {
        throw new IllegalStateException("암호화 키 형식이 올바르지 않습니다.");
      }
      byte[] decoded;
      try {
        decoded = Base64.getDecoder().decode(matcher.group(2));
      } catch (IllegalArgumentException e) {
        throw new IllegalStateException("암호화 키 형식이 올바르지 않습니다.");
      }
      if (decoded.length != KEY_BYTES) {
        throw new IllegalStateException("암호화 키는 32바이트여야 합니다.");
      }
      if (parsed.containsKey(version)) {
        throw new IllegalStateException("암호화 키 버전이 중복되었습니다.");
      }
      parsed.put(version, new SecretKeySpec(decoded, "AES"));
    }
    if (!parsed.containsKey(activeKeyVersion)) {
      throw new IllegalStateException("활성 암호화 키 버전이 키 목록에 없습니다.");
    }
    this.keys = Map.copyOf(parsed);
    this.activeKeyVersion = activeKeyVersion;
  }

  public String encrypt(String plain) {
    byte[] iv = new byte[IV_BYTES];
    random.nextBytes(iv);
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.ENCRYPT_MODE, keys.get(activeKeyVersion), new GCMParameterSpec(TAG_BITS, iv));
      byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
      byte[] combined = new byte[iv.length + sealed.length];
      System.arraycopy(iv, 0, combined, 0, iv.length);
      System.arraycopy(sealed, 0, combined, iv.length, sealed.length);
      return activePrefix() + Base64.getEncoder().encodeToString(combined);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("전화번호를 암호화하지 못했습니다.");
    }
  }

  public String decrypt(String stored) {
    if (stored == null) {
      return null;
    }
    if (!stored.contains(":")) {
      return stored;
    }
    Matcher matcher = STORED.matcher(stored);
    if (!matcher.matches()) {
      throw new IllegalStateException("전화번호 암호문 형식이 올바르지 않습니다.");
    }
    int version;
    try {
      version = Integer.parseInt(matcher.group(1));
    } catch (NumberFormatException e) {
      throw new IllegalStateException("전화번호 암호문 형식이 올바르지 않습니다.");
    }
    SecretKeySpec key = keys.get(version);
    if (key == null) {
      throw new IllegalStateException("전화번호 암호문의 키 버전을 찾을 수 없습니다.");
    }
    byte[] combined;
    try {
      combined = Base64.getDecoder().decode(matcher.group(2));
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("전화번호 암호문 형식이 올바르지 않습니다.");
    }
    if (combined.length < IV_BYTES + TAG_BYTES) {
      throw new IllegalStateException("전화번호 암호문 형식이 올바르지 않습니다.");
    }
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, combined, 0, IV_BYTES));
      byte[] plain = cipher.doFinal(combined, IV_BYTES, combined.length - IV_BYTES);
      return new String(plain, StandardCharsets.UTF_8);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("전화번호를 복호화하지 못했습니다.");
    }
  }

  public String activePrefix() {
    return "v" + activeKeyVersion + ":";
  }
}
