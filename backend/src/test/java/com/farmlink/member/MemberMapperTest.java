package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.member.domain.Member;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class MemberMapperTest extends IntegrationTestBase {

  private static final String EMAIL = "mapper@farm.com";
  private static final LocalDateTime LOCKED_UNTIL = LocalDateTime.of(2026, 12, 3, 11, 0);
  private static final LocalDateTime WITHDRAWN_AT = LocalDateTime.of(2026, 12, 2, 10, 0);

  @Autowired MemberMapper mapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  private long id;

  @BeforeEach
  void insertMember() {
    id = MemberFixture.insert(jdbc, passwordEncoder, EMAIL, "USER", "ACTIVE");
    jdbc.update(
        "UPDATE member SET region_code = '46', login_fail_count = 3, login_locked_until = ?,"
            + " withdrawn_at = ? WHERE id = ?",
        LOCKED_UNTIL,
        WITHDRAWN_AT,
        id);
  }

  @Test
  @DisplayName("[MEM-06] findById와 findByEmail은 로그인 실패 횟수, 잠금 시각, 탈퇴 시각을 읽는다")
  void readsLoginAndWithdrawalColumns() {
    for (Member member : new Member[] {mapper.findById(id), mapper.findByEmail(EMAIL)}) {
      assertThat(member.getLoginFailCount()).isEqualTo(3);
      assertThat(member.getLoginLockedUntil()).isEqualTo(LOCKED_UNTIL);
      assertThat(member.getWithdrawnAt()).isEqualTo(WITHDRAWN_AT);
    }
  }

  @Test
  @DisplayName("[MEM-06] findById와 findByEmail은 사용 안 함 지역 코드의 이름도 읽는다")
  void readsRegionName() {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '46'");

    assertThat(mapper.findById(id).getRegionName()).isEqualTo("전남");
    assertThat(mapper.findByEmail(EMAIL).getRegionName()).isEqualTo("전남");
  }

  @Test
  @DisplayName("[MEM-06] findByIdForUpdate는 회원 테이블의 모든 열을 읽고 조인 이름은 읽지 않는다")
  void lockedReadHasAllMemberColumns() {
    jdbc.update("UPDATE member SET grade_locked_until = '2027-01-31' WHERE id = ?", id);

    Member locked = mapper.findByIdForUpdate(id);

    assertThat(locked)
        .usingRecursiveComparison()
        .ignoringFields("password", "regionName", "gradeName")
        .isEqualTo(mapper.findById(id));
    assertThat(locked.getPassword()).isNotBlank();
    assertThat(locked.getRegionName()).isNull();
    assertThat(locked.getGradeName()).isNull();
  }

  @Test
  @DisplayName("[MEM-06] findByEmail은 password를 읽고 findById는 읽지 않는다")
  void passwordOnlyByEmail() {
    assertThat(mapper.findByEmail(EMAIL).getPassword()).isNotBlank();
    assertThat(mapper.findById(id).getPassword()).isNull();
  }
}
