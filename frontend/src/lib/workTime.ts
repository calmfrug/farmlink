import type { components } from '../api/schema';
import { formatWon } from './format';

type JobTimes = Pick<
  components['schemas']['JobSummary'],
  'startTime' | 'endTime' | 'workMinutes' | 'dailyWage' | 'hourlyWage'
>;

export type PaidJob = Pick<JobTimes, 'dailyWage' | 'hourlyWage'>;

const HOUR = 60;

function minutesOf(time: string): number {
  const [hours = 0, minutes = 0] = time.split(':').map(Number);
  return hours * HOUR + minutes;
}

export function workMinutesOf(startTime: string, endTime: string, restMinutes: number): number {
  return minutesOf(endTime) - minutesOf(startTime) - restMinutes;
}

export function dailyWageOf(hourlyWage: number, workMinutes: number): number {
  return Math.ceil((hourlyWage * workMinutes) / HOUR);
}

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

type DesiredPay = Pick<
  components['schemas']['SeekerPostSummary'],
  'desiredWage' | 'desiredWageType'
>;

export function desiredPayLabel(type: DesiredPay['desiredWageType']): string {
  return type === 'HOURLY' ? '희망 시급' : '희망 일당';
}

export function desiredPayText({ desiredWage, desiredWageType }: DesiredPay): string {
  return `${desiredPayLabel(desiredWageType)} ${formatWon(desiredWage)}`;
}

export function seatsOf(remaining: number, whenFull = '마감, 대기'): string {
  return remaining > 0 ? `${remaining}자리 남음` : whenFull;
}

export function payText(job: PaidJob): string {
  const { kind, amount } = payOf(job);
  return `${kind} ${formatWon(amount)}`;
}

type Settled = Pick<
  components['schemas']['SettlementItem'],
  'dailyWage' | 'hourlyWage' | 'workMinutes' | 'workDays'
>;

export function workedPayText(item: Settled): string {
  const worked =
    typeof item.hourlyWage === 'number' && typeof item.workMinutes === 'number'
      ? durationOf(item.workMinutes * item.workDays)
      : `${item.workDays}일`;
  return `${payText(item)}, ${worked}`;
}
