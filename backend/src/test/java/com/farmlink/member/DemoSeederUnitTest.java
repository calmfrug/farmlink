package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
  @DisplayName("시드 계정 8명의 created_at은 주입한 Clock 기준 30일 전이다")
  void accountsJoinThirtyDaysBeforeInjectedClock() throws Exception {
    MemberMapper mapper = mapperWithAdmin();
    Connection connection = connection();

    seeder(mapper, connection).run(null);

    ArgumentCaptor<Member> inserted = ArgumentCaptor.forClass(Member.class);
    verify(mapper, times(8)).insert(inserted.capture());
    assertThat(inserted.getAllValues())
        .extracting(Member::getCreatedAt)
        .containsOnly(NOW.minusDays(30));
  }

  @Test
  @DisplayName("시연 SQL을 돌린 커넥션을 돌려준다")
  void releasesScriptConnection() throws Exception {
    Connection connection = connection();

    seeder(mapperWithAdmin(), connection).run(null);

    verify(connection).close();
  }

  @Test
  @DisplayName("ADMIN_EMAIL과 다른 이메일의 관리자만 있으면 그 원인을 담은 예외로 실패한다")
  void otherAdminOnlyFailsWithCause() throws Exception {
    MemberMapper mapper = mock(MemberMapper.class);
    when(mapper.existsByMemberType(MemberType.ADMIN)).thenReturn(true);

    assertThatThrownBy(() -> seeder(mapper, connection()).run(null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("ADMIN_EMAIL과 다른 이메일의 관리자가 이미 있");
  }

  private static MemberMapper mapperWithAdmin() {
    MemberMapper mapper = mock(MemberMapper.class);
    Member admin = mock(Member.class);
    when(admin.getId()).thenReturn(1L);
    when(admin.getMemberType()).thenReturn(MemberType.ADMIN);
    when(mapper.findByEmail("fake-admin@farm.com")).thenReturn(admin);
    return mapper;
  }

  private static Connection connection() throws Exception {
    Connection connection = mock(Connection.class);
    when(connection.prepareStatement(anyString())).thenReturn(mock(PreparedStatement.class));
    Statement statement = mock(Statement.class);
    when(statement.getUpdateCount()).thenReturn(-1);
    when(connection.createStatement()).thenReturn(statement);
    return connection;
  }

  private static DemoSeeder seeder(MemberMapper mapper, Connection connection) throws Exception {
    PasswordEncoder encoder = mock(PasswordEncoder.class);
    when(encoder.encode(anyString())).thenReturn("hashed");
    DataSource dataSource = mock(DataSource.class);
    when(dataSource.getConnection()).thenReturn(connection);
    return new DemoSeeder(
        mapper,
        encoder,
        new AdminProperties("fake-admin@farm.com", "fakeadmin1234", true, false),
        new DemoProperties("FakeDemo1234!"),
        dataSource,
        Clock.fixed(Instant.from(NOW.atZone(SEOUL)), SEOUL));
  }
}
