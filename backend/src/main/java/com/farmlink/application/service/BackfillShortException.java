package com.farmlink.application.service;

public class BackfillShortException extends RuntimeException {

  public BackfillShortException() {
    super("잠근 앞쪽 대기자로 빈 날짜를 채우지 못했고 잠그지 않은 대기자가 남았다");
  }
}
