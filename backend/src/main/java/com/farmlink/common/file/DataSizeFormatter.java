package com.farmlink.common.file;

/** 바이트를 사용자에게 보일 크기 문구로 바꾼다. 버림 없이 MB, KB, 바이트 순으로 나누어떨어지는 단위를 쓴다. */
public final class DataSizeFormatter {

  private static final long KB = 1024L;
  private static final long MB = KB * 1024L;

  private DataSizeFormatter() {}

  public static String format(long bytes) {
    if (bytes < 0) return "무제한";
    if (bytes == 0) return "0바이트";
    if (bytes % MB == 0) return bytes / MB + "MB";
    if (bytes % KB == 0) return bytes / KB + "KB";
    return bytes + "바이트";
  }
}
