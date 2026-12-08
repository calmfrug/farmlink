package com.farmlink.common.security;

/** GET /api/auth/csrf 응답. */
public record CsrfTokenInfo(String token, String headerName) {}
