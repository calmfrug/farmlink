import type { components } from '../api/schema';

type JobTimes = Pick<
  components['schemas']['JobSummary'],
  'startTime' | 'endTime' | 'workMinutes' | 'dailyWage' | 'hourlyWage'
>;

export type PaidJob = Pick<JobTimes, 'dailyWage' | 'hourlyWage'>;

const HOUR = 60;

export function durationOf(minutes: number): string {
  const hours = Math.floor(minutes / HOUR);
  const rest = minutes % HOUR;
  return [hours > 0 ? `${hours}시간` : '', rest > 0 ? `${rest}분` : ''].filter(Boolean).join(' ');
}

export function workTimeOf({ startTime, endTime }: Pick<JobTimes, 'startTime' | 'endTime'>) {
  return typeof endTime === 'string' ? `${startTime}~${endTime}` : `${startTime} 시작`;
}

export function payOf({ dailyWage, hourlyWage }: PaidJob) {
  return typeof hourlyWage === 'number'
    ? ({ kind: '시급', amount: hourlyWage } as const)
    : ({ kind: '일당', amount: dailyWage } as const);
}

export function seatsOf(remaining: number, whenFull = '마감, 대기'): string {
  return remaining > 0 ? `${remaining}자리 남음` : whenFull;
}
