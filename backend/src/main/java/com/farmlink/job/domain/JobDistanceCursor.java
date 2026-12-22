package com.farmlink.job.domain;

import com.farmlink.common.cursor.CursorToken;

public record JobDistanceCursor(int offset) {

  public static final int DEPTH_MAX = 1000;
  public static final JobDistanceCursor START = new JobDistanceCursor(0);

  public static JobDistanceCursor parse(String cursor) {
    return CursorToken.parse(cursor, JobSort.distanceAsc.name(), JobDistanceCursor::read);
  }

  public String encode() {
    return new CursorToken(JobSort.distanceAsc.name(), Integer.toString(offset), 0).encode();
  }

  private static JobDistanceCursor read(CursorToken token) {
    int offset = Integer.parseInt(token.key());
    if (offset < 1
        || offset >= DEPTH_MAX
        || token.id() != 0
        || !Integer.toString(offset).equals(token.key())) {
      throw new IllegalArgumentException("커서 값이 범위 밖이다.");
    }
    return new JobDistanceCursor(offset);
  }
}
