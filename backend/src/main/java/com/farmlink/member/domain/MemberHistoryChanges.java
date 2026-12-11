package com.farmlink.member.domain;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public final class MemberHistoryChanges {

  private final Map<String, Object> changes = new LinkedHashMap<>();

  public MemberHistoryChanges track(String field, Object before, Object after) {
    if (!Objects.equals(before, after)) {
      changed(field, before, after);
    }
    return this;
  }

  public MemberHistoryChanges changed(String field, Object before, Object after) {
    Map<String, Object> change = new LinkedHashMap<>();
    change.put("before", before);
    change.put("after", after);
    changes.put(field, change);
    return this;
  }

  public MemberHistoryChanges created(String field, Object after) {
    Map<String, Object> change = new LinkedHashMap<>();
    change.put("after", after);
    changes.put(field, change);
    return this;
  }

  public MemberHistoryChanges put(String field, Object value) {
    changes.put(field, value);
    return this;
  }

  public boolean isEmpty() {
    return changes.isEmpty();
  }

  public Map<String, Object> toMap() {
    return changes;
  }
}
