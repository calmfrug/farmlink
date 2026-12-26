import { describe, expect, it } from 'vitest';
import { dailyWageOf, workMinutesOf } from './workTime';

describe('시급으로 계산한 하루 급여', () => {
  it.each([
    [12000, '09:00', '13:00', 0, 48000],
    [10010, '09:00', '09:50', 0, 8342],
    [10010, '08:00', '16:50', 30, 83417],
    [5000, '08:00', '17:00', 60, 40000],
  ])(
    '[JOB-01] Given 시급 %d원, %s~%s, 쉬는 시간 %d분, When 계산, Then 서버의 JobPay와 같은 %d원이다',
    (hourlyWage, startTime, endTime, restMinutes, dailyWage) => {
      expect(dailyWageOf(hourlyWage, workMinutesOf(startTime, endTime, restMinutes))).toBe(
        dailyWage,
      );
    },
  );
});
