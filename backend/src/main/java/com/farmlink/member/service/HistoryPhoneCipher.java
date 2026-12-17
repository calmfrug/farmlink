package com.farmlink.member.service;

import com.farmlink.common.privacy.PhoneCipher;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
public class HistoryPhoneCipher {

  private static final List<String> PHONE_FIELDS = List.of("before", "after");

  private final PhoneCipher cipher;
  private final JsonMapper jsonMapper;

  public HistoryPhoneCipher(PhoneCipher cipher, JsonMapper jsonMapper) {
    this.cipher = cipher;
    this.jsonMapper = jsonMapper;
  }

  public String encrypt(String changes) {
    return transform(changes, true);
  }

  public String decrypt(String changes) {
    return transform(changes, false);
  }

  private String transform(String changes, boolean encrypt) {
    if (changes == null) {
      return null;
    }
    try {
      JsonNode root = jsonMapper.readTree(changes);
      if (root == null || !root.isObject()) {
        return changes;
      }
      JsonNode phoneNode = root.get("phone");
      if (phoneNode == null || !phoneNode.isObject()) {
        return changes;
      }
      ObjectNode phone = (ObjectNode) phoneNode;
      boolean changed = false;
      for (String field : PHONE_FIELDS) {
        JsonNode value = phone.get(field);
        if (value == null || !value.isString()) {
          continue;
        }
        String plain = value.asString();
        phone.put(field, encrypt ? cipher.encrypt(cipher.decrypt(plain)) : cipher.decrypt(plain));
        changed = true;
      }
      if (!changed) {
        return changes;
      }
      return jsonMapper.writeValueAsString(root);
    } catch (JacksonException e) {
      throw new IllegalStateException("변경 이력의 전화번호를 처리하지 못했습니다.");
    }
  }
}
