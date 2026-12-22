package com.farmlink.seeker.domain;

import com.farmlink.common.cursor.CursorToken;
import com.farmlink.common.validation.PeriodRules;
import java.time.LocalDateTime;

public record SeekerPostCursor(LocalDateTime createdAt, long id) {

  private static final String SORT = "seekerLatest";

  public static SeekerPostCursor parse(String cursor) {
    return CursorToken.parse(cursor, SORT, SeekerPostCursor::read);
  }

  public static SeekerPostCursor after(SeekerPostRow last) {
    return new SeekerPostCursor(last.createdAt(), last.id());
  }

  public String encode() {
    return new CursorToken(SORT, createdAt.toString(), id).encode();
  }

  private static SeekerPostCursor read(CursorToken token) {
    LocalDateTime createdAt = LocalDateTime.parse(token.key());
    if (token.id() < 1
        || !createdAt.toString().equals(token.key())
        || createdAt.getNano() != 0
        || PeriodRules.outOfRange(createdAt.toLocalDate())) {
      throw new IllegalArgumentException("커서 값이 범위 밖이다.");
    }
    return new SeekerPostCursor(createdAt, token.id());
  }
}
