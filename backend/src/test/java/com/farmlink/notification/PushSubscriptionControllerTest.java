package com.farmlink.notification;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.notification.controller.PushController;
import com.farmlink.notification.mapper.PushSubscriptionMapper;
import com.farmlink.notification.service.PushSubscriptionService;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PushSubscriptionControllerTest {

  private final PushSubscriptionMapper mapper = mock(PushSubscriptionMapper.class);
  private final PushSubscriptionService service =
      new PushSubscriptionService(
          mapper,
          new PushProperties(
              List.of("fcm.googleapis.com"), "", 9, "", "", List.of(1, 5, 30, 120), 1),
          Clock.systemUTC());
  private final MockMvc mockMvc =
      MockMvcBuilders.standaloneSetup(new PushController(service)).build();

  @Test
  @DisplayName("[NOT-03] VAPID_PUBLIC_KEY 설정이 없는 서비스의 standalone 컨트롤러는 공개 키로 빈 문자열을 돌려준다")
  void returnsEmptyPublicKeyWhenNotConfigured() throws Exception {
    mockMvc
        .perform(get("/api/push/public-key"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.publicKey").value(""));
  }
}
