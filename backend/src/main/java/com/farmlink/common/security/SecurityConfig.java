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
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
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
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.util.HttpSessionMutexListener;

@Configuration
public class SecurityConfig {

  private static final String ADMIN = "ADMIN";
  private static final String USER = "USER";
  private static final String[] PUBLIC_GET = {
    "/api/jobs",
    "/api/jobs/date-counts",
    "/api/jobs/{id:\\d+}",
    "/api/jobs/{id:\\d+}/questions",
    "/api/files/{id:\\d+}",
    "/api/files/{id:\\d+}/thumbnail",
    "/api/codes/**",
    "/api/auth/csrf",
    "/actuator/health"
  };
  private static final String[] ACCESS_LOGGED_GET = {
    "/api/admin/members/{id}", "/api/admin/members/excel", "/api/admin/settlements/excel"
  };
  private static final String ME = "/api/members/me";
  private static final String MY_PASSWORD = "/api/members/me/password";
  private static final String ADMIN_OTP = "/api/admin/otp";
  private static final String ADMIN_OTP_CONFIRM = "/api/admin/otp/confirm";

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
                .deleteCookies("JSESSIONID")
                .logoutSuccessHandler(
                    (request, response, authentication) -> response.setStatus(204)))
        .sessionManagement(session ->
            session.sessionConcurrency(c ->
                c.maximumSessions(-1)
                    .sessionRegistry(sessionRegistry)
                    .expiredSessionStrategy(handlers)))
        .addFilterBefore(
            new ExpiredSessionLoginFilter(sessionRegistry), ConcurrentSessionFilter.class)
        .addFilterAfter(
            new MemberStatusFilter(memberStatusReader, passwordChangeAllowed(), otpSetupAllowed()),
            ConcurrentSessionFilter.class)
        .exceptionHandling(e -> e.authenticationEntryPoint(handlers).accessDeniedHandler(handlers))
        .requestCache(RequestCacheConfigurer::disable)
        .authorizeHttpRequests(a ->
            a.dispatcherTypeMatchers(DispatcherType.ERROR)
                .permitAll()
                .requestMatchers(HttpMethod.GET, PUBLIC_GET)
                .permitAll()
                .requestMatchers(HttpMethod.HEAD, PUBLIC_GET)
                .permitAll()
                .requestMatchers(
                    HttpMethod.POST,
                    "/api/auth/signup",
                    "/api/auth/login",
                    "/api/auth/password-reset-request",
                    "/api/auth/logout")
                .permitAll()
                .requestMatchers(HttpMethod.GET, ACCESS_LOGGED_GET)
                .access(sameOriginAdmin())
                .requestMatchers(HttpMethod.HEAD, ACCESS_LOGGED_GET)
                .access(sameOriginAdmin())
                .requestMatchers("/api/admin/**")
                .hasRole(ADMIN)
                .requestMatchers(HttpMethod.GET, ME)
                .hasAnyRole(USER, ADMIN)
                .requestMatchers(HttpMethod.PATCH, ME)
                .hasAnyRole(USER, ADMIN)
                .requestMatchers(HttpMethod.PATCH, MY_PASSWORD)
                .hasAnyRole(USER, ADMIN)
                .requestMatchers(HttpMethod.GET, "/api/seeker-posts", "/api/seeker-posts/{id:\\d+}")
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

  private static AuthorizationManager<RequestAuthorizationContext> sameOriginAdmin() {
    return AuthorizationManagers.allOf(
        AuthorityAuthorizationManager.hasRole(ADMIN),
        (authentication, context) ->
            new AuthorizationDecision(
                "same-origin".equals(context.getRequest().getHeader("Sec-Fetch-Site"))));
  }

  private static RequestMatcher passwordChangeAllowed() {
    PathPatternRequestMatcher.Builder path = PathPatternRequestMatcher.withDefaults();
    return new OrRequestMatcher(
        path.matcher(HttpMethod.GET, "/api/auth/csrf"),
        path.matcher(HttpMethod.GET, "/actuator/health"),
        path.matcher(HttpMethod.POST, "/api/auth/login"),
        path.matcher(HttpMethod.GET, ME),
        path.matcher(HttpMethod.PATCH, MY_PASSWORD));
  }

  private static RequestMatcher otpSetupAllowed() {
    PathPatternRequestMatcher.Builder path = PathPatternRequestMatcher.withDefaults();
    return new OrRequestMatcher(
        path.matcher(HttpMethod.GET, "/api/auth/csrf"),
        path.matcher(HttpMethod.GET, "/actuator/health"),
        path.matcher(HttpMethod.POST, "/api/auth/login"),
        path.matcher(HttpMethod.GET, ME),
        path.matcher(HttpMethod.POST, ADMIN_OTP),
        path.matcher(HttpMethod.POST, ADMIN_OTP_CONFIRM));
  }

  /** 이 빈 하나가 RequestRejectedHandler이기도 하다. 같은 타입의 빈이 둘이면 Security가 기본 핸들러로 돌아간다. */
  @Bean
  ApiSecurityHandlers apiSecurityHandlers() {
    return new ApiSecurityHandlers();
  }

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
    hosts.stream()
        .filter(h -> h.contains(":") || h.contains("/"))
        .findFirst()
        .ifPresent(h -> {
          throw new IllegalStateException(
              "farmlink.allowed-hosts(ALLOWED_HOSTS)에는 포트와 경로 없이 호스트 이름만 적습니다: " + h);
        });
    StrictHttpFirewall firewall = new StrictHttpFirewall();
    firewall.setAllowedHostnames(host -> hosts.contains(host.toLowerCase(Locale.ROOT)));
    return firewall;
  }

  @Bean
  CsrfTokenRepository csrfTokenRepository(
      @Value("${farmlink.cookie-secure:false}") boolean cookieSecure) {
    CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
    repository.setCookiePath("/");
    repository.setCookieCustomizer(c -> c.sameSite("Lax").secure(cookieSecure));
    return repository;
  }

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
  HttpSessionMutexListener httpSessionMutexListener() {
    return new HttpSessionMutexListener();
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }
}
