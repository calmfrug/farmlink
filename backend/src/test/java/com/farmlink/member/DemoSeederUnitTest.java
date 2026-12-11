package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.DemoSeeder;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

class DemoSeederUnitTest {

  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);

  @Test
  @DisplayName("시드 계정 8명의 created_at은 주입한 Clock의 시각이다")
  void accountsUseInjectedClock() throws Exception {
    MemberMapper mapper = mock(MemberMapper.class);
    Member admin = mock(Member.class);
    when(admin.getId()).thenReturn(1L);
    when(admin.getMemberType()).thenReturn(MemberType.ADMIN);
    when(mapper.findByEmail("fake-admin@farm.com")).thenReturn(admin);
    PasswordEncoder encoder = mock(PasswordEncoder.class);
    when(encoder.encode(anyString())).thenReturn("hashed");
    DataSource dataSource = mock(DataSource.class);
    Connection connection = mock(Connection.class);
    when(dataSource.getConnection()).thenReturn(connection);
    when(connection.prepareStatement(anyString())).thenReturn(mock(PreparedStatement.class));
    Statement statement = mock(Statement.class);
    when(statement.getUpdateCount()).thenReturn(-1);
    when(connection.createStatement()).thenReturn(statement);
    Clock clock = Clock.fixed(Instant.from(NOW.atZone(SEOUL)), SEOUL);

    new DemoSeeder(
            mapper,
            encoder,
            new AdminProperties("fake-admin@farm.com", "fakeadmin1234"),
            new DemoProperties("FakeDemo1234!"),
            dataSource,
            clock)
        .run(null);

    ArgumentCaptor<Member> inserted = ArgumentCaptor.forClass(Member.class);
    verify(mapper, times(8)).insert(inserted.capture());
    assertThat(inserted.getAllValues()).extracting(Member::getCreatedAt).containsOnly(NOW);
  }
}
