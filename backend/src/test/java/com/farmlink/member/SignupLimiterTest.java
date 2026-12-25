package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.service.SignupLimiter;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SignupLimiterTest {

  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  private static final Instant LAST_SECOND = Instant.parse("2031-04-01T14:59:59Z");

  private SignupLimiter limiter(Instant now) {
    return new SignupLimiter(Clock.fixed(now, KST), new SignupLimitProperties(2));
  }

  @Test
  @DisplayName("[MEM-01] 같은 IP는 하루에 한도만큼 가입하고 그다음은 SIGNUP_LIMIT이며, 다른 IP는 따로 센다")
  void sameIpIsLimitedPerDay() {
    SignupLimiter limiter = limiter(LAST_SECOND);
    limiter.acquire("203.0.113.1");
    limiter.acquire("203.0.113.1");

    assertThatThrownBy(() -> limiter.acquire("203.0.113.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SIGNUP_LIMIT));
    assertThatCode(() -> limiter.acquire("203.0.113.2")).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("[MEM-01] 가입에 실패해 자리를 돌려주면 같은 IP가 그 자리로 다시 가입한다")
  void releasedSlotCanBeReused() {
    SignupLimiter limiter = limiter(LAST_SECOND);
    limiter.acquire("203.0.113.1");
    limiter.acquire("203.0.113.1");

    limiter.release("203.0.113.1", LAST_SECOND.atZone(KST).toLocalDate());

    assertThatCode(() -> limiter.acquire("203.0.113.1")).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("[MEM-01] KST 날짜가 바뀌면 한도를 채운 IP도 다시 가입한다")
  void nextKstDayResetsCount() {
    MutableClock clock = new MutableClock(LAST_SECOND);
    SignupLimiter limiter = new SignupLimiter(clock, new SignupLimitProperties(2));
    limiter.acquire("203.0.113.1");
    limiter.acquire("203.0.113.1");

    clock.now = LAST_SECOND.plusSeconds(1);

    assertThatCode(() -> limiter.acquire("203.0.113.1")).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("[MEM-01] 자정 전에 잡은 자리를 자정 뒤에 돌려주면 새 날짜의 수를 줄이지 않는다")
  void releaseFromPreviousDayKeepsNewDayCount() {
    MutableClock clock = new MutableClock(LAST_SECOND);
    SignupLimiter limiter = new SignupLimiter(clock, new SignupLimitProperties(2));
    LocalDate yesterday = limiter.acquire("203.0.113.1");
    clock.now = LAST_SECOND.plusSeconds(1);
    limiter.acquire("203.0.113.1");
    limiter.acquire("203.0.113.1");

    limiter.release("203.0.113.1", yesterday);

    assertThatThrownBy(() -> limiter.acquire("203.0.113.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SIGNUP_LIMIT));
  }

  private static final class MutableClock extends Clock {
    private Instant now;

    private MutableClock(Instant now) {
      this.now = now;
    }

    @Override
    public ZoneId getZone() {
      return KST;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
