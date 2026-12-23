package com.farmlink.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import org.apache.coyote.AbstractProtocol;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;

/** MockMvc에는 요청 스레드가 없어 실제 Tomcat으로 본다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RequestThreadLimitTest extends IntegrationTestBase {

  @Autowired WebServerApplicationContext context;

  @Test
  @DisplayName("Tomcat 요청 스레드는 application.yml 값 50개까지다")
  void maxThreadsMatchesApplicationYml() {
    TomcatWebServer server = (TomcatWebServer) context.getWebServer();
    AbstractProtocol<?> protocol =
        (AbstractProtocol<?>) server.getTomcat().getConnector().getProtocolHandler();

    assertThat(protocol.getMaxThreads()).isEqualTo(50);
  }
}
