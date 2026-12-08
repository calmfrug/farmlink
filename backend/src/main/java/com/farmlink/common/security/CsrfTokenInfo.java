package com.farmlink.common.security;

public record CsrfTokenInfo(String token, String headerName) {}
