package com.farmlink.common.search;

public final class LikeEscaper {

  private LikeEscaper() {}

  public static String escape(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
