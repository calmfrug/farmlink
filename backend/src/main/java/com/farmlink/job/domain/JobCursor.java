package com.farmlink.job.domain;

import com.farmlink.common.cursor.CursorToken;
import com.farmlink.common.validation.PeriodRules;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record JobCursor(JobSort sort, Object key, long id) {

  public static JobCursor parse(String cursor, JobSort sort) {
    return CursorToken.parse(cursor, sort.name(), token -> read(token, sort));
  }

  public static JobCursor after(JobSummaryRow last, JobSort sort) {
    Object key =
        switch (sort) {
          case latest -> last.createdAt();
          case wageDesc -> last.dailyWage();
          case workDateAsc -> last.firstWorkDate();
          case distanceAsc -> throw new IllegalArgumentException("거리순은 JobDistanceCursor를 쓴다.");
        };
    return new JobCursor(sort, key, last.id());
  }

  public static JobCursor at(JobScanEndRow end, JobSort sort) {
    Object key =
        switch (sort) {
          case latest -> end.createdAt();
          case wageDesc -> end.dailyWage();
          case workDateAsc -> end.firstWorkDate();
          case distanceAsc -> throw new IllegalArgumentException("거리순은 JobDistanceCursor를 쓴다.");
        };
    return new JobCursor(sort, key, end.id());
  }

  public String encode() {
    return new CursorToken(sort.name(), key.toString(), id).encode();
  }

  public String column() {
    return sort.cursorColumn();
  }

  public String comparison() {
    return sort.cursorComparison();
  }

  public String reverseComparison() {
    return "<".equals(sort.cursorComparison()) ? ">" : "<";
  }

  private static JobCursor read(CursorToken token, JobSort sort) {
    Object key =
        switch (sort) {
          case latest -> LocalDateTime.parse(token.key());
          case wageDesc -> Integer.valueOf(token.key());
          case workDateAsc -> LocalDate.parse(token.key());
          case distanceAsc -> throw new IllegalArgumentException("거리순은 JobDistanceCursor를 쓴다.");
        };
    if (token.id() < 1 || !key.toString().equals(token.key()) || outOfRange(key)) {
      throw new IllegalArgumentException("커서 값이 범위 밖이다.");
    }
    return new JobCursor(sort, key, token.id());
  }

  private static boolean outOfRange(Object key) {
    return switch (key) {
      case LocalDateTime createdAt ->
          createdAt.getNano() != 0 || PeriodRules.outOfRange(createdAt.toLocalDate());
      case LocalDate workDate -> PeriodRules.outOfRange(workDate);
      case Integer wage -> wage < 0;
      default -> true;
    };
  }
}
