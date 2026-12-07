package com.farmlink.common.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** X-Request-Id를 받거나 만들어 MDC와 응답 헤더에 둔다. springSecurityFilterChain보다 앞이다. */
@Component
public class RequestIdFilter extends OncePerRequestFilter implements Ordered {

  public static final String HEADER = "X-Request-Id";
  public static final String MDC_KEY = "requestId";
  public static final String ATTRIBUTE = RequestIdFilter.class.getName() + ".REQUEST_ID";
  private static final Pattern VALID = Pattern.compile("[A-Za-z0-9-]{1,64}");

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE;
  }

  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  @Override
  protected boolean shouldNotFilterAsyncDispatch() {
    return false;
  }

  private static String resolve(HttpServletRequest request) {
    String incoming = request.getHeader(HEADER);
    return incoming != null && VALID.matcher(incoming).matches()
        ? incoming
        : UUID.randomUUID().toString();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    // ERROR·ASYNC 재디스패치에는 처음 정한 값을 그대로 쓴다.
    String id = request.getAttribute(ATTRIBUTE) instanceof String s ? s : resolve(request);
    request.setAttribute(ATTRIBUTE, id);
    response.setHeader(HEADER, id);
    MDC.put(MDC_KEY, id);
    try {
      chain.doFilter(request, response);
    } finally {
      MDC.remove(MDC_KEY);
    }
  }
}
