package com.farmlink.common.security;

import com.farmlink.common.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 인증된 요청마다 회원 상태를 읽어 ACTIVE가 아니면 세션을 무효화하고 401 UNAUTHORIZED다(ARCHITECTURE "계층별 보안 책임"). 정지·탈퇴 때의 세션
 * 만료가 실패했을 때의 보완 수단이다. 빈으로 등록하면 서블릿 필터로도 등록되므로 SecurityConfig가 직접 만든다.
 */
public class MemberStatusFilter extends OncePerRequestFilter {

  private static final RequestMatcher LOGIN =
      PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/login");

  private final MemberStatusReader memberStatusReader;
  private final SecurityContextHolderStrategy contextHolder =
      SecurityContextHolder.getContextHolderStrategy();

  public MemberStatusFilter(MemberStatusReader memberStatusReader) {
    this.memberStatusReader = memberStatusReader;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    Authentication authentication = contextHolder.getContext().getAuthentication();
    // 인증은 로그인 API만 만들고 주체는 항상 LoginMember다. 그 밖의 주체(테스트의 가짜 세션)는 확인하지 않는다.
    if (authentication != null
        && authentication.getPrincipal() instanceof LoginMember member
        && !memberStatusReader.isActive(member.id())) {
      HttpSession session = request.getSession(false);
      if (session != null) {
        session.invalidate();
      }
      contextHolder.clearContext();
      // 로그인 요청은 남은 옛 세션만 버리고 새 자격 증명으로 판정을 계속한다.
      if (!LOGIN.matches(request)) {
        ApiSecurityHandlers.write(response, ErrorCode.UNAUTHORIZED);
        return;
      }
    }
    chain.doFilter(request, response);
  }
}
