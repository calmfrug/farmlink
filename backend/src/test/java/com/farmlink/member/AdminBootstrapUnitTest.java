package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.AdminBootstrap;
import jakarta.validation.Validation;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AdminBootstrapUnitTest {

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
  private final Logger logger = (Logger) LoggerFactory.getLogger(AdminBootstrap.class);

  @BeforeEach
  void captureLogs() {
    logs.start();
    logger.addAppender(logs);
  }

  @AfterEach
  void releaseLogs() {
    logger.detachAppender(logs);
  }

  @ParameterizedTest(name = "비밀번호 {0}")
  @CsvSource({"짧음,abc123", "숫자 없음,abcdefghij"})
  @DisplayName("규칙을 어긴 ADMIN_PASSWORD는 예외로 실패하고 회원이 생기지 않으며 메시지에 비밀번호가 없다")
  void invalidPasswordFails(String label, String password) {
    assertThatThrownBy(() -> run("admin@farm.com", password))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageNotContaining(password);
    verify(mapper, never()).insert(any(Member.class));
  }

  @Test
  @DisplayName("형식이 아닌 ADMIN_EMAIL은 예외로 실패한다")
  void invalidEmailFails() {
    assertThatThrownBy(() -> run("not-an-email", "admin1234"))
        .isInstanceOf(IllegalStateException.class);
    verify(mapper, never()).insert(any(Member.class));
  }

  @Test
  @DisplayName("ADMIN이 이미 있으면 규칙을 어긴 ADMIN_PASSWORD여도 예외 없이 아무것도 하지 않는다")
  void existingAdminWinsOverInvalidPassword() {
    when(mapper.existsByMemberType(MemberType.ADMIN)).thenReturn(true);

    assertThatCode(() -> run("admin@farm.com", "abc")).doesNotThrowAnyException();
    verify(mapper, never()).insert(any(Member.class));
  }

  @ParameterizedTest(name = "email={0}, password={1}")
  @CsvSource(
      value = {"admin@farm.com,", ",admin1234", ",", "'  ',admin1234", "admin@farm.com,'  '"})
  @DisplayName("ADMIN_EMAIL이나 ADMIN_PASSWORD가 없으면 회원이 생기지 않고 WARN 로그가 남으며 예외가 없다")
  void missingValuesWarn(String email, String password) {
    assertThatCode(() -> run(email, password)).doesNotThrowAnyException();

    verify(mapper, never()).insert(any(Member.class));
    assertThat(logs.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
  }

  @Test
  @DisplayName("실행 로그에 비밀번호와 이메일 전체가 없다")
  void logsHideSecrets() {
    run("admin@farm.com", "admin1234");
    when(mapper.existsByEmail("admin@farm.com")).thenReturn(true);
    run("admin@farm.com", "admin1234");
    run("", "admin1234");

    assertThat(logs.list).isNotEmpty();
    assertThat(logs.list)
        .extracting(ILoggingEvent::getFormattedMessage)
        .noneMatch(m -> m.contains("admin1234") || m.contains("admin@farm.com"));
  }

  @Test
  @DisplayName("관리자를 만들면 created_at과 updated_at에 고정 시계의 시각을 넣는다")
  void insertsAdminWithFixedClockTime() {
    run("admin@farm.com", "admin1234");

    ArgumentCaptor<Member> inserted = ArgumentCaptor.forClass(Member.class);
    verify(mapper).insert(inserted.capture());
    assertThat(inserted.getValue().getCreatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 9, 0));
    assertThat(inserted.getValue().getUpdatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 1, 9, 0));
  }

  private void run(String email, String password) {
    new AdminBootstrap(
            mapper,
            new BCryptPasswordEncoder(4),
            Validation.buildDefaultValidatorFactory().getValidator(),
            new AdminProperties(email, password),
            Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneId.of("Asia/Seoul")))
        .run(null);
  }
}
