package com.farmlink.notification;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.notification.dto.NotificationInputRules;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class PushSubscriptionApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final String VAPID_PUBLIC_KEY = "farmlink-test-vapid-public-key";
  private static final String ENDPOINT = "https://fcm.googleapis.com/fcm/send/member";
  private static final String P256DH = p256dh("one");
  private static final String AUTH = auth("one");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long memberId;
  private long otherId;
  private MockHttpSession member;
  private MockHttpSession other;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    memberId = MemberFixture.insert(jdbc, encoder, "push-member@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, encoder, "push-other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "push-admin@farm.com", "ADMIN", "ACTIVE");
    member = login("push-member@farm.com");
    other = login("push-other@farm.com");
    admin = login("push-admin@farm.com");
  }

  @Test
  @DisplayName("[NOT-03] 허용 호스트의 https endpoint와 형식이 맞는 키로 구독을 저장하면 200이고 subscriptionCount가 1이다")
  void savesSubscription() throws Exception {
    subscribe(member, ENDPOINT, P256DH, AUTH)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pushEnabled").value(true))
        .andExpect(jsonPath("$.subscriptionCount").value(1));

    Map<String, Object> row = row(ENDPOINT);
    assertThat(row.get("member_id")).isEqualTo(memberId);
    assertThat(row.get("p256dh")).isEqualTo(P256DH);
    assertThat(row.get("auth")).isEqualTo(AUTH);
  }

  @Test
  @DisplayName("[NOT-03] 같은 endpoint를 다른 키로 다시 저장하면 행이 하나이고 키가 두 번째 값이다")
  void resavingEndpointUpdatesKeys() throws Exception {
    subscribe(member, ENDPOINT, P256DH, AUTH).andExpect(status().isOk());
    doReturn(NOW.plusSeconds(60)).when(clock).instant();

    subscribe(member, ENDPOINT, p256dh("two"), auth("two"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(1));

    assertThat(countAll()).isEqualTo(1);
    Map<String, Object> row = row(ENDPOINT);
    assertThat(row.get("p256dh")).isEqualTo(p256dh("two"));
    assertThat(row.get("auth")).isEqualTo(auth("two"));
    assertThat(row.get("created_at")).isEqualTo(NOW_KST);
    assertThat(row.get("updated_at")).isEqualTo(NOW_KST.plusSeconds(60));
  }

  @Test
  @DisplayName(
      "[NOT-03] http endpoint, 허용 밖 호스트, 앞에 허용 호스트를 붙인 다른 호스트, 사용자 정보가 있는 주소를 저장하면 400이고 행이 없다")
  void rejectsInvalidEndpoints() throws Exception {
    List<String> endpoints =
        List.of(
            "http://fcm.googleapis.com/fcm/send/member",
            "https://example.com/fcm/send/member",
            "https://fcm.googleapis.com.example.com/fcm/send/member",
            "https://evilfcm.googleapis.com/x",
            "https://fcm.googleapis.com@example.com/x");

    for (String endpoint : endpoints) {
      subscribe(member, endpoint, P256DH, AUTH)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors.length()").value(1))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("endpoint"))
          .andExpect(
              jsonPath("$.fieldErrors[0].message").value(NotificationInputRules.ENDPOINT_MESSAGE));
      assertThat(countAll()).isZero();
    }
  }

  @Test
  @DisplayName("[NOT-03] 허용 호스트의 하위 도메인 endpoint를 저장하면 200이다")
  void acceptsSubdomainOfAllowedHost() throws Exception {
    subscribe(member, "https://push.fcm.googleapis.com/fcm/send/member", P256DH, AUTH)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(1));

    assertThat(countAll()).isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-03] p256dh가 B로 시작하는 87자, auth가 22자 URL 안전 Base64가 아니면 각각 400이고 행이 없다")
  void rejectsInvalidKeys() throws Exception {
    List<KeyCase> cases =
        List.of(
            new KeyCase("", AUTH, "p256dh", NotificationInputRules.REQUIRED),
            new KeyCase(null, AUTH, "p256dh", NotificationInputRules.REQUIRED),
            new KeyCase("bad.key", AUTH, "p256dh", NotificationInputRules.KEY_MESSAGE),
            new KeyCase("a".repeat(101), AUTH, "p256dh", NotificationInputRules.KEY_MESSAGE),
            new KeyCase("p256dh_key-1", AUTH, "p256dh", NotificationInputRules.KEY_MESSAGE),
            new KeyCase(P256DH.substring(1), AUTH, "p256dh", NotificationInputRules.KEY_MESSAGE),
            new KeyCase(P256DH + "A", AUTH, "p256dh", NotificationInputRules.KEY_MESSAGE),
            new KeyCase(
                "A" + P256DH.substring(1), AUTH, "p256dh", NotificationInputRules.KEY_MESSAGE),
            new KeyCase(
                P256DH.substring(0, 86) + "=", AUTH, "p256dh", NotificationInputRules.KEY_MESSAGE),
            new KeyCase(P256DH, "", "auth", NotificationInputRules.REQUIRED),
            new KeyCase(P256DH, null, "auth", NotificationInputRules.REQUIRED),
            new KeyCase(P256DH, "bad+auth", "auth", NotificationInputRules.KEY_MESSAGE),
            new KeyCase(P256DH, "a".repeat(51), "auth", NotificationInputRules.KEY_MESSAGE),
            new KeyCase(P256DH, "auth_key-1", "auth", NotificationInputRules.KEY_MESSAGE),
            new KeyCase(P256DH, AUTH.substring(1), "auth", NotificationInputRules.KEY_MESSAGE),
            new KeyCase(P256DH, AUTH + "A", "auth", NotificationInputRules.KEY_MESSAGE));

    for (KeyCase keyCase : cases) {
      subscribeRaw(member, subscriptionJson(ENDPOINT, keyCase.p256dh(), keyCase.auth()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors.length()").value(1))
          .andExpect(jsonPath("$.fieldErrors[0].field").value(keyCase.field()))
          .andExpect(jsonPath("$.fieldErrors[0].message").value(keyCase.message()));
      assertThat(countAll()).isZero();
    }
  }

  @Test
  @DisplayName("[NOT-03] 회원 A가 저장한 endpoint를 회원 B가 저장하면 소유가 B이고 A의 subscriptionCount는 0이다")
  void transferringEndpointChangesOwner() throws Exception {
    subscribe(member, ENDPOINT, P256DH, AUTH)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(1));
    doReturn(NOW.plusSeconds(60)).when(clock).instant();

    subscribe(other, ENDPOINT, p256dh("other"), auth("other"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(1));

    assertThat(countAll()).isEqualTo(1);
    assertThat(row(ENDPOINT).get("member_id")).isEqualTo(otherId);
    mockMvc
        .perform(get("/api/members/me/notification-setting").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(0));
  }

  @Test
  @DisplayName("[NOT-03] 구독 5개를 가진 회원이 6번째를 저장하면 개수는 5이고 가장 먼저 만든 구독만 없다")
  void deletesOldestOnSixthSubscription() throws Exception {
    for (int i = 0; i < 5; i++) {
      saveAt(member, endpoint(i), NOW.plusSeconds(i));
    }

    subscribeAt(member, endpoint(5), NOW.plusSeconds(10))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(5));

    assertThat(countAll()).isEqualTo(5);
    assertThat(countByEndpoint(endpoint(0))).isZero();
    for (int i = 1; i <= 5; i++) {
      assertThat(countByEndpoint(endpoint(i))).isEqualTo(1);
    }
  }

  @Test
  @DisplayName(
      "[NOT-03] 다른 회원의 endpoint로 해지하면 204이고 남으며, 내 endpoint와 없는 endpoint 해지는 204이고 내 구독만 사라진다")
  void unsubscribesOnlyOwnEndpoint() throws Exception {
    String otherEndpoint = "https://fcm.googleapis.com/fcm/send/other";
    subscribe(member, ENDPOINT, P256DH, AUTH).andExpect(status().isOk());
    subscribe(other, otherEndpoint, P256DH, AUTH).andExpect(status().isOk());

    unsubscribe(member, otherEndpoint)
        .andExpect(status().isNoContent())
        .andExpect(jsonPath("$.code").doesNotExist());
    assertThat(countByEndpoint(otherEndpoint)).isEqualTo(1);
    assertThat(countByEndpoint(ENDPOINT)).isEqualTo(1);

    unsubscribe(member, "https://fcm.googleapis.com/fcm/send/missing")
        .andExpect(status().isNoContent());
    assertThat(countByEndpoint(ENDPOINT)).isEqualTo(1);

    unsubscribe(member, ENDPOINT).andExpect(status().isNoContent());
    assertThat(countByEndpoint(ENDPOINT)).isZero();
    assertThat(countByEndpoint(otherEndpoint)).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[NOT-03] 설정 행이 없는 회원은 수신 설정이 true이고, false로 바꾸면 응답과 다음 조회가 false이며, pushEnabled가 없으면 400이다")
  void getsAndUpdatesNotificationSetting() throws Exception {
    mockMvc
        .perform(get("/api/members/me/notification-setting").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pushEnabled").value(true))
        .andExpect(jsonPath("$.subscriptionCount").value(0));

    mockMvc
        .perform(
            withToken(patch("/api/members/me/notification-setting"))
                .session(member)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pushEnabled\":false}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pushEnabled").value(false));

    mockMvc
        .perform(get("/api/members/me/notification-setting").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pushEnabled").value(false));

    mockMvc
        .perform(
            withToken(patch("/api/members/me/notification-setting"))
                .session(member)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("pushEnabled"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(NotificationInputRules.REQUIRED));
  }

  @Test
  @DisplayName("[NOT-03] 관리자는 다섯 엔드포인트에서 403 FORBIDDEN이고 비로그인은 401 UNAUTHORIZED이다")
  void deniesAdminAndAnonymous() throws Exception {
    List<Call> calls =
        List.of(
            new Call("GET", "/api/push/public-key", null),
            new Call("POST", "/api/push/subscriptions", subscriptionJson(ENDPOINT, P256DH, AUTH)),
            new Call(
                "POST",
                "/api/push/subscriptions/unsubscribe",
                "{\"endpoint\":\"" + ENDPOINT + "\"}"),
            new Call("GET", "/api/members/me/notification-setting", null),
            new Call("PATCH", "/api/members/me/notification-setting", "{\"pushEnabled\":false}"));

    for (Call call : calls) {
      mockMvc
          .perform(request(call))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
      mockMvc
          .perform(request(call).session(admin))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
  }

  @Test
  @DisplayName("[NOT-03] VAPID_PUBLIC_KEY 설정이 있으면 공개 키 조회는 그 값이다")
  void returnsPublicKey() throws Exception {
    mockMvc
        .perform(get("/api/push/public-key").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.publicKey").value(VAPID_PUBLIC_KEY));
  }

  @Test
  @DisplayName("[NOT-03] 구독 5개를 가진 회원이 다른 회원의 더 오래된 endpoint를 저장하면 그 구독이 남고 원래 5개 중 가장 먼저 만든 것이 없다")
  void transferredEndpointGetsNewCreatedAt() throws Exception {
    String otherEndpoint = "https://fcm.googleapis.com/fcm/send/other-old";
    subscribeAt(other, otherEndpoint, NOW.minusSeconds(100)).andExpect(status().isOk());
    for (int i = 0; i < 5; i++) {
      saveAt(member, endpoint(i), NOW.plusSeconds(i));
    }

    subscribeAt(member, otherEndpoint, NOW.plusSeconds(60))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(5));

    assertThat(countAll()).isEqualTo(5);
    assertThat(countByEndpoint(otherEndpoint)).isEqualTo(1);
    assertThat(row(otherEndpoint).get("member_id")).isEqualTo(memberId);
    assertThat(countByEndpoint(endpoint(0))).isZero();
    for (int i = 1; i < 5; i++) {
      assertThat(countByEndpoint(endpoint(i))).isEqualTo(1);
    }
  }

  @Test
  @DisplayName("[NOT-03] 443이 아닌 포트가 붙은 허용 호스트 주소를 저장하면 400이고 행이 없으며 :443이 붙은 주소는 200이다")
  void acceptsOnlyPort443OrNoPort() throws Exception {
    subscribe(member, "https://fcm.googleapis.com:8443/x", P256DH, AUTH)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("endpoint"))
        .andExpect(
            jsonPath("$.fieldErrors[0].message").value(NotificationInputRules.ENDPOINT_MESSAGE));
    assertThat(countAll()).isZero();

    subscribe(member, "https://fcm.googleapis.com:443/x", P256DH, AUTH)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(1));
    assertThat(countAll()).isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-03] 구독이 6개인 회원이 가장 오래된 endpoint를 다시 저장하면 그 구독은 남고 그다음으로 오래된 것이 없다")
  void resavingOldestEndpointKeepsItAndDeletesNextOldest() throws Exception {
    for (int i = 0; i < 6; i++) {
      LocalDateTime createdAt = NOW_KST.plusSeconds(i);
      jdbc.update(
          "INSERT INTO push_subscription (member_id, endpoint, p256dh, auth, created_at, updated_at)"
              + " VALUES (?, ?, ?, ?, ?, ?)",
          memberId,
          endpoint(i),
          P256DH,
          AUTH,
          createdAt,
          createdAt);
    }

    subscribeAt(member, endpoint(0), NOW.plusSeconds(60))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(5));

    assertThat(countAll()).isEqualTo(5);
    assertThat(countByEndpoint(endpoint(0))).isEqualTo(1);
    assertThat(countByEndpoint(endpoint(1))).isZero();
    for (int i = 2; i < 6; i++) {
      assertThat(countByEndpoint(endpoint(i))).isEqualTo(1);
    }
  }

  @Test
  @DisplayName("[NOT-03] 내 구독이 있을 때 ASCII가 아닌 endpoint로 해지하면 204이고 내 구독은 남는다")
  void unsubscribingNonAsciiEndpointDoesNothing() throws Exception {
    subscribe(member, ENDPOINT, P256DH, AUTH).andExpect(status().isOk());

    unsubscribe(member, "https://fcm.googleapis.com/푸시").andExpect(status().isNoContent());

    assertThat(countByEndpoint(ENDPOINT)).isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-03] 대소문자만 다른 두 endpoint를 저장하면 행이 둘이다")
  void treatsCaseDifferentEndpointsAsDistinct() throws Exception {
    subscribe(member, "https://fcm.googleapis.com/fcm/send/Case", P256DH, AUTH)
        .andExpect(status().isOk());
    subscribe(member, "https://fcm.googleapis.com/fcm/send/case", P256DH, AUTH)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.subscriptionCount").value(2));

    assertThat(countAll()).isEqualTo(2);
  }

  @Test
  @DisplayName(
      "[NOT-03] ASCII가 아닌 endpoint, 500자를 넘는 endpoint, 사용자 정보가 있는 허용 호스트 주소를 저장하면 400이고 행이 없다")
  void rejectsMalformedEndpointValues() throws Exception {
    List<String> endpoints =
        List.of(
            "https://fcm.googleapis.com/푸시",
            "https://fcm.googleapis.com/" + "a".repeat(500),
            "https://user@fcm.googleapis.com/fcm/send/member");

    for (String endpoint : endpoints) {
      subscribe(member, endpoint, P256DH, AUTH)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors.length()").value(1))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("endpoint"))
          .andExpect(
              jsonPath("$.fieldErrors[0].message").value(NotificationInputRules.ENDPOINT_MESSAGE));
      assertThat(countAll()).isZero();
    }
  }

  @Test
  @DisplayName("[NOT-03] endpoint가 없거나 500자를 넘는 해지 요청은 400 INVALID_INPUT field endpoint이다")
  void rejectsInvalidUnsubscribeRequest() throws Exception {
    List<UnsubscribeCase> cases =
        List.of(
            new UnsubscribeCase("{}", NotificationInputRules.REQUIRED),
            new UnsubscribeCase(
                "{\"endpoint\":\"" + "https://fcm.googleapis.com/" + "a".repeat(500) + "\"}",
                NotificationInputRules.ENDPOINT_MESSAGE));

    for (UnsubscribeCase unsubscribeCase : cases) {
      mockMvc
          .perform(
              withToken(post("/api/push/subscriptions/unsubscribe"))
                  .session(member)
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(unsubscribeCase.body()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors.length()").value(1))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("endpoint"))
          .andExpect(jsonPath("$.fieldErrors[0].message").value(unsubscribeCase.message()));
    }
  }

  private record KeyCase(String p256dh, String auth, String field, String message) {}

  private record UnsubscribeCase(String body, String message) {}

  private record Call(String method, String path, String body) {}

  private static String endpoint(int index) {
    return "https://fcm.googleapis.com/fcm/send/%d".formatted(index);
  }

  private ResultActions subscribe(
      MockHttpSession session, String endpoint, String p256dh, String auth) throws Exception {
    return subscribeRaw(session, subscriptionJson(endpoint, p256dh, auth));
  }

  private ResultActions subscribeRaw(MockHttpSession session, String json) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/push/subscriptions"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json));
  }

  private void saveAt(MockHttpSession session, String endpoint, Instant at) throws Exception {
    subscribeAt(session, endpoint, at).andExpect(status().isOk());
  }

  private ResultActions subscribeAt(MockHttpSession session, String endpoint, Instant at)
      throws Exception {
    doReturn(at).when(clock).instant();
    return subscribe(session, endpoint, P256DH, AUTH);
  }

  private ResultActions unsubscribe(MockHttpSession session, String endpoint) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/push/subscriptions/unsubscribe"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"endpoint\":\"" + endpoint + "\"}"));
  }

  private MockHttpServletRequestBuilder request(Call call) {
    MockHttpServletRequestBuilder builder =
        switch (call.method()) {
          case "GET" -> get(call.path());
          case "POST" -> post(call.path());
          case "PATCH" -> patch(call.path());
          default -> throw new IllegalArgumentException(call.method());
        };
    if (call.body() != null) {
      builder.contentType(MediaType.APPLICATION_JSON).content(call.body());
    }
    return withToken(builder);
  }

  private static String subscriptionJson(String endpoint, String p256dh, String auth) {
    List<String> parts = new ArrayList<>();
    if (endpoint != null) {
      parts.add("\"endpoint\":\"" + endpoint + "\"");
    }
    if (p256dh != null) {
      parts.add("\"p256dh\":\"" + p256dh + "\"");
    }
    if (auth != null) {
      parts.add("\"auth\":\"" + auth + "\"");
    }
    return "{" + String.join(",", parts) + "}";
  }

  private long countAll() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM push_subscription", Long.class);
  }

  private long countByEndpoint(String endpoint) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM push_subscription WHERE endpoint = ?", Long.class, endpoint);
  }

  private Map<String, Object> row(String endpoint) {
    return jdbc.queryForMap("SELECT * FROM push_subscription WHERE endpoint = ?", endpoint);
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }

  private static String p256dh(String tag) {
    String body = tag + "_p256dh-";
    return "B" + body + "k".repeat(86 - body.length());
  }

  private static String auth(String tag) {
    String body = tag + "_auth-";
    return body + "k".repeat(22 - body.length());
  }
}
