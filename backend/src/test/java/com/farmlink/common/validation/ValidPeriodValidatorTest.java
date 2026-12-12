package com.farmlink.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ValidPeriodValidatorTest {

  private static final LocalDate BEFORE_MIN = LocalDate.of(999, 12, 31);
  private static final LocalDate AFTER_MAX = LocalDate.of(10000, 1, 1);

  private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
  private static final Validator validator = FACTORY.getValidator();

  @ValidPeriod
  record Limited(LocalDate from, LocalDate to) implements DatePeriod {}

  @ValidPeriod(limitDays = false)
  record Unlimited(LocalDate from, LocalDate to) implements DatePeriod {}

  @AfterAll
  static void closeFactory() {
    FACTORY.close();
  }

  @Test
  @DisplayName("검사할 값이 null이면 기간 검사는 통과한다")
  void nullValueIsValid() {
    assertThat(new ValidPeriodValidator().isValid(null, null)).isTrue();
  }

  @Test
  @DisplayName("from·to가 둘 다 범위 안이고 순서가 맞으면 통과한다")
  void validPeriodPasses() {
    assertThat(validator.validate(new Limited(date(2031, 1, 1), date(2031, 1, 31)))).isEmpty();
  }

  @Test
  @DisplayName("initialize 없이 만든 검사기도 애너테이션 기본값처럼 367일 기간을 거절한다")
  void uninitializedValidatorLimitsDays() {
    ConstraintValidatorContext context = mock(ConstraintValidatorContext.class, RETURNS_DEEP_STUBS);

    boolean valid =
        new ValidPeriodValidator()
            .isValid(new Limited(date(2031, 1, 1), date(2032, 1, 2)), context);

    assertThat(valid).isFalse();
  }

  @Test
  @DisplayName("from만 있으면 순서·최대 일수 검사 없이 통과한다")
  void fromOnlyPasses() {
    assertThat(validator.validate(new Limited(date(2031, 1, 1), null))).isEmpty();
  }

  @Test
  @DisplayName("to만 있으면 순서·최대 일수 검사 없이 통과한다")
  void toOnlyPasses() {
    assertThat(validator.validate(new Limited(null, date(2031, 1, 1)))).isEmpty();
  }

  @Test
  @DisplayName("from·to가 둘 다 없으면 통과한다")
  void emptyPeriodPasses() {
    assertThat(validator.validate(new Limited(null, null))).isEmpty();
  }

  @Test
  @DisplayName("DATE 범위 양 끝(1000-01-01, 9999-12-31)은 통과한다")
  void dateRangeBoundsPass() {
    assertThat(validator.validate(new Unlimited(PeriodRules.DATE_MIN, PeriodRules.DATE_MAX)))
        .isEmpty();
  }

  @Test
  @DisplayName("from이 DATE 범위 밖이면 field from, 날짜 범위 문구다")
  void fromOutOfRange() {
    assertThat(violations(new Limited(BEFORE_MIN, date(2031, 1, 1))))
        .containsExactly(tuple("from", PeriodRules.DATE_RANGE_MESSAGE));
  }

  @Test
  @DisplayName("to가 DATE 범위 밖이면 field to, 날짜 범위 문구다")
  void toOutOfRange() {
    assertThat(violations(new Limited(date(2031, 1, 1), AFTER_MAX)))
        .containsExactly(tuple("to", PeriodRules.DATE_RANGE_MESSAGE));
  }

  @Test
  @DisplayName("from·to가 둘 다 DATE 범위 밖이면 from만 알린다")
  void fromIsReportedFirst() {
    assertThat(violations(new Limited(AFTER_MAX, BEFORE_MIN)))
        .containsExactly(tuple("from", PeriodRules.DATE_RANGE_MESSAGE));
  }

  @Test
  @DisplayName("범위 검사가 순서 검사보다 먼저다")
  void rangeIsCheckedBeforeOrder() {
    assertThat(violations(new Limited(date(2031, 1, 1), BEFORE_MIN)))
        .containsExactly(tuple("to", PeriodRules.DATE_RANGE_MESSAGE));
  }

  @Test
  @DisplayName("from > to이면 field to, 순서 문구다")
  void reversedOrder() {
    assertThat(violations(new Limited(date(2031, 1, 2), date(2031, 1, 1))))
        .containsExactly(tuple("to", PeriodRules.PERIOD_ORDER_MESSAGE));
  }

  @Test
  @DisplayName("양 끝 포함 366일은 통과한다")
  void maxDaysPasses() {
    assertThat(validator.validate(new Limited(date(2031, 1, 1), date(2032, 1, 1)))).isEmpty();
  }

  @Test
  @DisplayName("양 끝 포함 367일이면 field to, 최대 기간 문구다")
  void overMaxDays() {
    assertThat(violations(new Limited(date(2031, 1, 1), date(2032, 1, 2))))
        .containsExactly(tuple("to", PeriodRules.PERIOD_MAX_MESSAGE));
  }

  @Test
  @DisplayName("limitDays = false면 367일 넘는 기간도 통과한다")
  void unlimitedSkipsMaxDays() {
    assertThat(validator.validate(new Unlimited(date(2031, 1, 1), date(2035, 1, 1)))).isEmpty();
  }

  @Test
  @DisplayName("limitDays = false여도 from > to이면 field to, 순서 문구다")
  void unlimitedKeepsOrderCheck() {
    assertThat(violations(new Unlimited(date(2031, 1, 2), date(2031, 1, 1))))
        .containsExactly(tuple("to", PeriodRules.PERIOD_ORDER_MESSAGE));
  }

  @Test
  @DisplayName("limitDays = false여도 from이 DATE 범위 밖이면 field from, 날짜 범위 문구다")
  void unlimitedKeepsRangeCheck() {
    assertThat(violations(new Unlimited(BEFORE_MIN, date(2031, 1, 1))))
        .containsExactly(tuple("from", PeriodRules.DATE_RANGE_MESSAGE));
  }

  private List<Tuple> violations(Object request) {
    Set<ConstraintViolation<Object>> found = validator.validate(request);
    return found.stream().map(v -> tuple(v.getPropertyPath().toString(), v.getMessage())).toList();
  }

  private static LocalDate date(int year, int month, int day) {
    return LocalDate.of(year, month, day);
  }
}
