const kstDate = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});

export function todayKst(): string {
  return kstDate.format(new Date());
}

const kstDateTime = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});

const TIME_LENGTH = 5;

export function formatDate(value: string): string {
  return kstDate.format(new Date(value));
}

export function formatDateTime(value: string): string {
  const parts = new Map(
    kstDateTime.formatToParts(new Date(value)).map((part) => [part.type, part.value]),
  );
  const part = (type: Intl.DateTimeFormatPartTypes) => parts.get(type) ?? '';
  return `${part('year')}-${part('month')}-${part('day')} ${part('hour')}:${part('minute')}`;
}

export function formatTime(value: string): string {
  return formatDateTime(value).slice(-TIME_LENGTH);
}

export function addDays(isoDate: string, days: number): string {
  const [year = 0, month = 1, day = 1] = isoDate.split('-').map(Number);
  return new Date(Date.UTC(year, month - 1, day + days)).toISOString().slice(0, 10);
}

export function formatMonthDay(isoDate: string): string {
  const [, month = 1, day = 1] = isoDate.split('-').map(Number);
  return `${month}/${day}`;
}

export function formatMonthDays(isoDates: readonly string[]): string {
  return isoDates.map(formatMonthDay).join(', ');
}

export const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'] as const;

export function weekdayOf(isoDate: string): string {
  const [year = 0, month = 1, day = 1] = isoDate.split('-').map(Number);
  return WEEKDAYS[new Date(Date.UTC(year, month - 1, day)).getUTCDay()] ?? '';
}

const DAY_MS = 86_400_000;

export function daysBetween(from: string, to: string): number {
  return Math.round((Date.parse(to) - Date.parse(from)) / DAY_MS);
}

export function monthOf(isoDate: string): number {
  return Number(isoDate.slice(5, 7));
}

export function dayOfMonth(isoDate: string): number {
  return Number(isoDate.slice(8, 10));
}

export function formatDay(isoDate: string): string {
  return `${monthOf(isoDate)}월 ${dayOfMonth(isoDate)}일 ${weekdayOf(isoDate)}요일`;
}

export function daysAgoText(value: string): string {
  const days = daysBetween(formatDate(value), todayKst());
  if (days <= 0) {
    return '오늘';
  }
  return days === 1 ? '어제' : `${days}일 전에`;
}

export function formatShortDay(isoDate: string): string {
  return `${monthOf(isoDate)}월 ${dayOfMonth(isoDate)}일`;
}

export function formatPastDay(isoDate: string): string {
  const year = isoDate.slice(0, 4);
  const day = formatShortDay(isoDate);
  return year === todayKst().slice(0, 4) ? day : `${year}년 ${day}`;
}

export function formatDayRange(first: string, last: string): string {
  return first === last
    ? formatShortDay(first)
    : `${formatShortDay(first)} ~ ${formatShortDay(last)}`;
}

export function formatRecentTime(value: string): string {
  const date = formatDate(value);
  const today = todayKst();
  const day = date === today ? '오늘' : date === addDays(today, -1) ? '어제' : formatShortDay(date);
  return `${day} ${formatTime(value)}`;
}
