package com.farmlink.common.security;

import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@Transactional
class EndpointAccessTableTest extends IntegrationTestBase {

  private static final String MISSING_ID = "999999999";
  private static final String BROKEN_JSON = "{";

  private static final String EXPECTED =
      """
      /api/admin/access-logs GET | 401 | 403 | 200
      /api/admin/attendance-disputes GET | 401 | 403 | 200
      /api/admin/attendance-disputes/{id} GET | 401 | 403 | 404
      /api/admin/attendance-disputes/{id}/accept POST | 401 | 403 | 400
      /api/admin/attendance-disputes/{id}/dismiss POST | 401 | 403 | 400
      /api/admin/batch/daily POST | 401 | 403 | 400
      /api/admin/batch/executions GET | 401 | 403 | 200
      /api/admin/batch/failed-dates GET | 401 | 403 | 200
      /api/admin/blocks GET | 401 | 403 | 200
      /api/admin/blocks/{id}/release POST | 401 | 403 | 400
      /api/admin/codes/{groupCode} GET | 401 | 403 | 200
      /api/admin/codes/{groupCode} POST | 401 | 403 | 400
      /api/admin/codes/{groupCode}/{code} PATCH | 401 | 403 | 400
      /api/admin/jobs GET | 401 | 403 | 200
      /api/admin/jobs/{id} GET | 401 | 403 | 404
      /api/admin/jobs/{id}/hide POST | 401 | 403 | 400
      /api/admin/jobs/{id}/questions/{questionId} DELETE | 401 | 403 | 404
      /api/admin/jobs/{id}/unblind POST | 401 | 403 | 404
      /api/admin/members GET | 401 | 403 | 200
      /api/admin/members POST | 401 | 403 | 400
      /api/admin/members/excel GET | 401 | 403 | 200
      /api/admin/members/{id} GET | 401 | 403 | 404
      /api/admin/members/{id} PATCH | 401 | 403 | 400
      /api/admin/members/{id}/grade PUT | 401 | 403 | 400
      /api/admin/members/{id}/history GET | 401 | 403 | 404
      /api/admin/members/{id}/password-reset-request DELETE | 401 | 403 | 400
      /api/admin/members/{id}/reset-password POST | 401 | 403 | 400
      /api/admin/members/{id}/resume POST | 401 | 403 | 400
      /api/admin/members/{id}/suspend POST | 401 | 403 | 400
      /api/admin/members/{id}/withdraw POST | 401 | 403 | 400
      /api/admin/otp POST | 401 | 403 | 200
      /api/admin/otp/confirm POST | 401 | 403 | 400
      /api/admin/pending-counts GET | 401 | 403 | 200
      /api/admin/push-outbox GET | 401 | 403 | 200
      /api/admin/push-outbox/summary GET | 401 | 403 | 200
      /api/admin/push-outbox/{id}/retry POST | 401 | 403 | 404
      /api/admin/reports GET | 401 | 403 | 200
      /api/admin/reports/{id} GET | 401 | 403 | 404
      /api/admin/reports/{id}/accept POST | 401 | 403 | 400
      /api/admin/reports/{id}/dismiss POST | 401 | 403 | 400
      /api/admin/seeker-posts GET | 401 | 403 | 200
      /api/admin/seeker-posts/{id}/hide POST | 401 | 403 | 400
      /api/admin/seeker-posts/{id}/unblind POST | 401 | 403 | 404
      /api/admin/settlements/excel GET | 401 | 403 | 400
      /api/admin/stats GET | 401 | 403 | 400
      /api/admin/stats/excel GET | 401 | 403 | 400
      /api/applications/mine GET | 401 | 200 | 403
      /api/applications/mine/today GET | 401 | 200 | 403
      /api/applications/{id} GET | 401 | 404 | 403
      /api/applications/{id}/accept POST | 401 | 404 | 403
      /api/applications/{id}/cancel POST | 401 | 400 | 403
      /api/applications/{id}/cancel-remaining POST | 401 | 404 | 403
      /api/applications/{id}/reject POST | 401 | 400 | 403
      /api/applications/{id}/reviews POST | 401 | 400 | 403
      /api/applications/{id}/schedules GET | 401 | 404 | 403
      /api/auth/csrf GET | 200 | 200 | 200
      /api/auth/login POST | 400 | 400 | 400
      /api/auth/password-reset-request POST | 400 | 400 | 400
      /api/auth/signup POST | 400 | 400 | 400
      /api/codes/{groupCode} GET | 200 | 200 | 200
      /api/favorite-workers GET | 401 | 200 | 403
      /api/favorite-workers POST | 401 | 400 | 403
      /api/favorite-workers/{workerId} DELETE | 401 | 404 | 403
      /api/favorite-workers/{workerId}/offers POST | 401 | 400 | 403
      /api/favorite-workers/{workerId}/state GET | 401 | 404 | 403
      /api/files/{fileId} GET | 404 | 404 | 404
      /api/files/{fileId}/thumbnail GET | 404 | 404 | 404
      /api/jobs GET | 200 | 200 | 200
      /api/jobs POST | 401 | 400 | 403
      /api/jobs/date-counts GET | 400 | 400 | 400
      /api/jobs/mine GET | 401 | 200 | 403
      /api/jobs/mine/open-dates GET | 401 | 200 | 403
      /api/jobs/{id} DELETE | 401 | 404 | 403
      /api/jobs/{id} GET | 404 | 404 | 404
      /api/jobs/{id} PATCH | 401 | 400 | 403
      /api/jobs/{id}/applications GET | 401 | 404 | 403
      /api/jobs/{id}/applications POST | 401 | 400 | 403
      /api/jobs/{id}/cancel POST | 401 | 400 | 403
      /api/jobs/{id}/files POST | 401 | 415 | 403
      /api/jobs/{id}/files/{fileId} DELETE | 401 | 404 | 403
      /api/jobs/{id}/offers GET | 401 | 404 | 403
      /api/jobs/{id}/questions GET | 404 | 404 | 404
      /api/jobs/{id}/questions POST | 401 | 400 | 403
      /api/jobs/{id}/questions/{questionId} DELETE | 401 | 404 | 403
      /api/jobs/{id}/questions/{questionId}/answer PUT | 401 | 400 | 403
      /api/members/me DELETE | 401 | 400 | 403
      /api/members/me GET | 401 | 200 | 200
      /api/members/me PATCH | 401 | 400 | 400
      /api/members/me/grade-history GET | 401 | 200 | 403
      /api/members/me/grade-progress GET | 401 | 200 | 403
      /api/members/me/notification-setting GET | 401 | 200 | 403
      /api/members/me/notification-setting PATCH | 401 | 400 | 403
      /api/members/me/password PATCH | 401 | 400 | 400
      /api/members/{id}/profile GET | 401 | 404 | 403
      /api/members/{id}/reviews GET | 401 | 404 | 403
      /api/notifications GET | 401 | 200 | 403
      /api/notifications/read-all POST | 401 | 204 | 403
      /api/notifications/unread-count GET | 401 | 200 | 403
      /api/notifications/{id}/read POST | 401 | 404 | 403
      /api/offers/received GET | 401 | 200 | 403
      /api/offers/{id}/accept POST | 401 | 404 | 403
      /api/offers/{id}/cancel POST | 401 | 404 | 403
      /api/offers/{id}/decline POST | 401 | 404 | 403
      /api/push/public-key GET | 401 | 200 | 403
      /api/push/subscriptions POST | 401 | 400 | 403
      /api/push/subscriptions/unsubscribe POST | 401 | 400 | 403
      /api/reports POST | 401 | 400 | 403
      /api/reports/mine GET | 401 | 200 | 403
      /api/schedules/{id}/attendance PATCH | 401 | 400 | 403
      /api/schedules/{id}/check-in POST | 401 | 400 | 403
      /api/schedules/{id}/dispute POST | 401 | 400 | 403
      /api/seeker-posts GET | 401 | 200 | 200
      /api/seeker-posts POST | 401 | 400 | 403
      /api/seeker-posts/mine GET | 401 | 200 | 403
      /api/seeker-posts/{id} GET | 401 | 404 | 404
      /api/seeker-posts/{id} PATCH | 401 | 400 | 403
      /api/seeker-posts/{id}/close POST | 401 | 404 | 403
      /api/seeker-posts/{id}/offers POST | 401 | 400 | 403
      /api/settlements GET | 401 | 400 | 403
      /api/settlements/{id}/paid POST | 401 | 404 | 403
      """;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  RequestMappingHandlerMapping handlerMapping;

  @Test
  @DisplayName("모든 /api 핸들러를 비로그인, 회원, 관리자로 부르면 표에 적은 상태가 온다. 표에 없는 핸들러가 있으면 실패한다")
  void everyHandlerAnswersAsTableSays() throws Exception {
    UsernamePasswordAuthenticationToken user = login("access-user@farm.com", "USER");
    UsernamePasswordAuthenticationToken admin = login("access-admin@farm.com", "ADMIN");

    List<String> actual = new ArrayList<>();
    for (String endpoint : endpoints()) {
      actual.add(
          "%s | %d | %d | %d"
              .formatted(
                  endpoint,
                  status(endpoint, null),
                  status(endpoint, user),
                  status(endpoint, admin)));
    }

    assertThat(actual)
        .as("핸들러 | 비로그인 | 회원 | 관리자. 새 핸들러는 API 문서의 권한대로 EXPECTED에 더하세요")
        .containsExactlyElementsOf(EXPECTED.lines().toList());
  }

  private List<String> endpoints() {
    return handlerMapping.getHandlerMethods().keySet().stream()
        .flatMap(info ->
            info.getPatternValues().stream()
                .filter(pattern -> pattern.startsWith("/api/"))
                .flatMap(
                    pattern -> methods(info).map(method -> withoutRegex(pattern) + " " + method)))
        .sorted()
        .toList();
  }

  private static String withoutRegex(String pattern) {
    return pattern.replaceAll(":[^}]+}", "}");
  }

  private static Stream<String> methods(RequestMappingInfo info) {
    assertThat(info.getMethodsCondition().getMethods()).as("HTTP 메서드가 없는 매핑: " + info).isNotEmpty();
    return info.getMethodsCondition().getMethods().stream().map(Enum::name);
  }

  private int status(String endpoint, UsernamePasswordAuthenticationToken login) throws Exception {
    String[] parts = endpoint.split(" ");
    String path = parts[0].replace("{groupCode}", "REGION").replaceAll("\\{\\w+}", MISSING_ID);
    HttpMethod method = HttpMethod.valueOf(parts[1]);
    MockHttpServletRequestBuilder request = sameOrigin(withToken(request(method, path)));
    if (method != HttpMethod.GET) {
      request.contentType(MediaType.APPLICATION_JSON).content(BROKEN_JSON);
    }
    if (login != null) {
      request.with(authentication(login));
    }
    return mockMvc.perform(request).andReturn().getResponse().getStatus();
  }

  private UsernamePasswordAuthenticationToken login(String email, String type) {
    long id = MemberFixture.insert(jdbc, encoder, email, type, "ACTIVE");
    return UsernamePasswordAuthenticationToken.authenticated(
        new LoginMember(id, type, 0, false, false),
        null,
        List.of(new SimpleGrantedAuthority("ROLE_" + type)));
  }
}
