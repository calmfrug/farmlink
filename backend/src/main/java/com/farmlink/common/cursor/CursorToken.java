package com.farmlink.common.cursor;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.util.Base64;
import java.util.List;
import java.util.function.Function;

public record CursorToken(String sort, String key, long id) {

  public static final String INVALID_MESSAGE = "목록 위치가 올바르지 않습니다. 처음부터 다시 검색하세요.";

  private static final String SEPARATOR = "|";

  public String encode() {
    String text = String.join(SEPARATOR, sort, key, Long.toString(id));
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(text.getBytes(StandardCharsets.UTF_8));
  }

  public static <T> T parse(String cursor, String sort, Function<CursorToken, T> reader) {
    try {
      CursorToken token = decode(cursor);
      if (!token.sort().equals(sort) || !token.encode().equals(cursor)) {
        throw invalid();
      }
      return reader.apply(token);
    } catch (IllegalArgumentException | DateTimeException e) {
      throw invalid();
    }
  }

  private static CursorToken decode(String cursor) {
    String text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
    String[] parts = text.split("\\|", -1);
    if (parts.length != 3) {
      throw new IllegalArgumentException();
    }
    return new CursorToken(parts[0], parts[1], Long.parseLong(parts[2]));
  }

  private static BusinessException invalid() {
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError("cursor", INVALID_MESSAGE)));
  }
}
