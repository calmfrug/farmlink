package com.farmlink.common.exception;

import com.farmlink.common.file.DataSizeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.stereotype.Component;

@Component
public class PayloadTooLargeMessage {

  private final MultipartProperties multipart;

  public PayloadTooLargeMessage(MultipartProperties multipart) {
    this.multipart = multipart;
  }

  public String text() {
    long file = multipart.getMaxFileSize().toBytes();
    long request = multipart.getMaxRequestSize().toBytes();
    List<String> clauses = new ArrayList<>();
    if (isLimited(file)) clauses.add("파일은 " + DataSizeFormatter.format(file) + " 이하");
    if (isLimited(request)) clauses.add("요청 전체는 " + DataSizeFormatter.format(request) + " 이하");
    if (clauses.isEmpty()) return "요청이 너무 큽니다.";
    return "요청이 너무 큽니다. " + String.join(", ", clauses) + "여야 합니다.";
  }

  public ErrorResponse response() {
    ErrorCode code = ErrorCode.PAYLOAD_TOO_LARGE;
    return new ErrorResponse(code.name(), text(), List.of());
  }

  private static boolean isLimited(long bytes) {
    return bytes >= 0;
  }
}
