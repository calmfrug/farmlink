package com.farmlink.common.security;

import jakarta.servlet.DispatcherType;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.firewall.StrictHttpFirewall;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.session.ConcurrentSessionFilter;
import org.springframework.security.web.session.HttpSessionEventPublisher;

/**
 * 필터 체인. 처리 순서는 요청 ID 필터 → 방화벽 → CSRF → LogoutFilter → 인증 → ConcurrentSessionFilter →
 * MemberStatusFilter → URL 역할 규칙 → MVC다(ARCHITECTURE "계층별 보안 책임").
 */
@Configuration
public class SecurityConfig {

  private static final String ADMIN = "ADMIN";
  private static final String USER = "USER";

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      ApiSecurityHandlers handlers,
      SessionRegistry sessionRegistry,
      SecurityContextRepository securityContextRepository,
      MemberStatusReader memberStatusReader,
      CsrfTokenRepository csrfRepository)
      throws Exception {
    http.securityContext(c -> c.securityContextRepository(securityContextRepository))
        .csrf(csrf ->
            csrf.csrfTokenRepository(csrfRepository)
                .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
        .logout(logout ->
            logout
                .logoutRequestMatcher(
                    PathPatternRequestMatcher.withDefaults()
                        .matcher(HttpMethod.POST, "/api/auth/logout"))
                .invalidateHttpSession(true)
                .deleteCookies("JSESSIONID", "XSRF-TOKEN")
                .logoutSuccessHandler(
                    (request, response, authentication) -> response.setStatus(204)))
        .sessionManagement(session ->
            session.sessionConcurrency(c ->
                c.maximumSessions(-1)
                    .sessionRegistry(sessionRegistry)
                    .expiredSessionStrategy(handlers)))
        .addFilterAfter(new MemberStatusFilter(memberStatusReader), ConcurrentSessionFilter.class)
        .exceptionHandling(e -> e.authenticationEntryPoint(handlers).accessDeniedHandler(handlers))
        .requestCache(RequestCacheConfigurer::disable)
        .authorizeHttpRequests(a ->
            a.dispatcherTypeMatchers(DispatcherType.ERROR)
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/jobs")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/jobs/{id:\\d+}")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/files/{id:\\d+}")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/codes/**")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/auth/csrf")
                .permitAll()
                .requestMatchers(
                    HttpMethod.POST, "/api/auth/signup", "/api/auth/login", "/api/auth/logout")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/health")
                .permitAll()
                .requestMatchers("/api/admin/**")
                .hasRole(ADMIN)
                .requestMatchers(HttpMethod.GET, "/api/members/me")
                .hasAnyRole(USER, ADMIN)
                .requestMatchers(HttpMethod.PATCH, "/api/members/me")
                .hasAnyRole(USER, ADMIN)
                .requestMatchers(HttpMethod.PATCH, "/api/members/me/password")
                .hasAnyRole(USER, ADMIN)
                .requestMatchers("/api/**")
                .hasRole(USER)
                .requestMatchers(
                    "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**")
                .hasRole(ADMIN)
                .anyRequest()
                .denyAll());
    return http.build();
  }

  /** 이 빈 하나가 RequestRejectedHandler이기도 하다. 같은 타입의 빈이 둘이면 Security가 기본 핸들러로 돌아간다. */
  @Bean
  ApiSecurityHandlers apiSecurityHandlers() {
    return new ApiSecurityHandlers();
  }

  /** 이상 경로, 허용하지 않는 메서드 이름, 허용 목록 밖 Host를 거절한다. Host는 포트 없이 이름만 비교한다. */
  @Bean
  StrictHttpFirewall httpFirewall(
      @Value("${farmlink.allowed-hosts:localhost,127.0.0.1}") String allowedHosts) {
    Set<String> hosts =
        Arrays.stream(allowedHosts.split(","))
            .map(h -> h.trim().toLowerCase(Locale.ROOT))
            .filter(h -> !h.isEmpty())
            .collect(Collectors.toUnmodifiableSet());
    if (hosts.isEmpty()) {
      throw new IllegalStateException("farmlink.allowed-hosts(ALLOWED_HOSTS)가 비어 있습니다.");
    }
    StrictHttpFirewall firewall = new StrictHttpFirewall();
    firewall.setAllowedHostnames(host -> hosts.contains(host.toLowerCase(Locale.ROOT)));
    return firewall;
  }

  /** 필터 체인과 로그인(LoginSessionHandler의 토큰 교체)이 같은 저장소를 쓴다. */
  @Bean
  CsrfTokenRepository csrfTokenRepository(
      @Value("${farmlink.cookie-secure:false}") boolean cookieSecure) {
    CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
    repository.setCookiePath("/");
    repository.setCookieCustomizer(c -> c.sameSite("Lax").secure(cookieSecure));
    return repository;
  }

  /** Spring Security 기본값과 같은 구성이다. 필터 체인과 로그인(LoginSessionHandler)이 같은 저장소를 쓴다. */
  @Bean
  SecurityContextRepository securityContextRepository() {
    return new DelegatingSecurityContextRepository(
        new RequestAttributeSecurityContextRepository(),
        new HttpSessionSecurityContextRepository());
  }

  @Bean
  SessionRegistry sessionRegistry() {
    return new SessionRegistryImpl();
  }

  @Bean
  HttpSessionEventPublisher httpSessionEventPublisher() {
    return new HttpSessionEventPublisher();
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  /**
   * 로그인은 AuthService와 LoginSessionHandler가 하므로 이 저장소는 비어 있다. Boot가 임시 비밀번호 사용자를 만들지 않게 막는 자리표시다.
   */
  @Bean
  UserDetailsService userDetailsService() {
    return new InMemoryUserDetailsManager();
  }
}
