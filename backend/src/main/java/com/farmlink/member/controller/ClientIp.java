package com.farmlink.member.controller;

import jakarta.servlet.http.HttpServletRequest;

final class ClientIp {

  private ClientIp() {}

  static String of(HttpServletRequest request) {
    String forwarded = request.getHeader("X-Forwarded-For");
    return forwarded == null || forwarded.isBlank() ? request.getRemoteAddr() : forwarded.strip();
  }
}
