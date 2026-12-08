package com.farmlink.member;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.farmlink.support.IntegrationTestBase;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/** 두 요청이 실제로 커밋해야 하므로 트랜잭션 롤백을 쓰지 않고 만든 행을 직접 지운다. */
class SignupConcurrencyTest extends IntegrationTestBase {

  private static final String EMAIL = "race@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @MockitoSpyBean PasswordEncoder passwordEncoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member WHERE email = ?", EMAIL);
  }

  @Test
  @DisplayName("[MEM-01] 같은 이메일 가입 2건이 동시에 오면 201 하나, 409 DUPLICATE 하나다")
  void concurrentSignup() throws Exception {
    // 비밀번호 해시는 중복 검사 뒤, INSERT 앞이다. 두 요청을 여기서 만나게 해 둘 다 중복 검사를 통과시킨다.
    CyclicBarrier bothPassedCheck = new CyclicBarrier(2);
    doAnswer(
            invocation -> {
              bothPassedCheck.await(10, TimeUnit.SECONDS);
              return invocation.callRealMethod();
            })
        .when(passwordEncoder)
        .encode(any());

    Callable<String> request =
        () -> {
          var response =
              mockMvc
                  .perform(
                      withToken(post("/api/auth/signup"))
                          .contentType(MediaType.APPLICATION_JSON)
                          .content(
                              """
                              {"email":"%s","password":"farm1234","name":"김농부",
                               "phone":"010-1234-5678"}
                              """
                                  .formatted(EMAIL)))
                  .andReturn()
                  .getResponse();
          String body = response.getContentAsString();
          return response.getStatus() + (body.contains("\"DUPLICATE\"") ? " DUPLICATE" : "");
        };

    try (var executor = Executors.newFixedThreadPool(2)) {
      List<String> results =
          executor.invokeAll(List.of(request, request)).stream().map(f -> f.resultNow()).toList();

      assertThat(results).containsExactlyInAnyOrder("201", "409 DUPLICATE");
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE email = ?", Integer.class, EMAIL))
        .isEqualTo(1);
  }
}
