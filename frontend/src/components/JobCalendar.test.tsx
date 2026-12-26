import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { dateButton, removeButton } from '../testing/calendar';
import { AstryxProviders } from '../routes/AstryxProviders';
import { JobCalendar } from './JobCalendar';

function Harness({ initial }: { initial: string[] }) {
  const [dates, setDates] = useState(initial);
  return (
    <AstryxProviders>
      <JobCalendar selected={dates} onChange={setDates} />
    </AstryxProviders>
  );
}

const day = dateButton;

function decemberDates(from: number, to: number): string[] {
  return Array.from({ length: to - from + 1 }, (_, index) => `2026-12-${from + index}`);
}

describe('JobCalendar', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-12T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('[JOB-01] (E-08) Given 달력, When 렌더, Then 오늘과 오늘 이전 날짜, E-08 범위 끝 다음 날짜가 aria-disabled="true"이고 내일과 범위 끝 날짜는 고를 수 있다 (가짜 시계)', async () => {
    const user = userEvent.setup();
    render(<Harness initial={[]} />);

    expect(day('2026-12-11')).toHaveAttribute('aria-disabled', 'true');
    expect(day('2026-12-12')).toHaveAttribute('aria-disabled', 'true');
    expect(day('2026-12-13')).not.toHaveAttribute('aria-disabled');

    await user.click(screen.getByRole('button', { name: '다음 5주' }));

    expect(day('2027-02-10')).not.toHaveAttribute('aria-disabled');
    expect(day('2027-02-11')).toHaveAttribute('aria-disabled', 'true');
    await user.click(day('2027-02-10'));
    expect(day('2027-02-10')).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: '다음 5주' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );
  });

  it('[JOB-01] (E-08) Given 최대 개수(PRD 6절)만큼 선택, When 렌더, Then 선택하지 않은 날짜가 모두 비활성이다. 하나를 [x]로 빼면 다시 고를 수 있다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={decemberDates(13, 26)} />);

    for (const iso of decemberDates(27, 31)) {
      expect(day(iso)).toHaveAttribute('aria-disabled', 'true');
    }
    expect(day('2026-12-26')).not.toHaveAttribute('aria-disabled');

    await user.click(removeButton('2026-12-13'));

    for (const iso of decemberDates(27, 31)) {
      expect(day(iso)).not.toHaveAttribute('aria-disabled');
    }
  });

  it('[JOB-01] Given 오늘이 선택 불가, When 렌더, Then 오늘만 aria-current가 date이고 선택 불가 날짜는 모두 aria-disabled다', () => {
    render(<Harness initial={[]} />);

    expect(day('2026-12-12')).toHaveAttribute('aria-current', 'date');
    expect(day('2026-12-12')).toHaveAttribute('aria-disabled', 'true');
    expect(day('2026-12-13')).not.toHaveAttribute('aria-current');
  });

  it('[JOB-01] Given 날짜 3개 선택, When 렌더, Then 고른 날짜 목록에 날짜 3개와 [x]가 보인다', () => {
    render(<Harness initial={['2026-12-15', '2026-12-13', '2026-12-20']} />);

    const list = screen.getByRole('list', { name: '고른 날짜 3일' });
    expect(
      within(list)
        .getAllByRole('listitem')
        .map((item) => item.textContent),
    ).toEqual([
      expect.stringContaining('12/13 일'),
      expect.stringContaining('12/15 화'),
      expect.stringContaining('12/20 일'),
    ]);
    expect(
      within(list)
        .getAllByRole('button')
        .map((button) => button.getAttribute('aria-label')),
    ).toEqual(['12월 13일 일요일 빼기', '12월 15일 화요일 빼기', '12월 20일 일요일 빼기']);
  });

  it('[JOB-01] Given 달력, When 날짜 셋을 누름, Then 목록이 "고른 날짜 3일"이고 날짜순이며 한 날짜를 다시 누르면 빠진다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={[]} />);

    await user.click(day('2026-12-20'));
    await user.click(day('2026-12-14'));
    await user.click(day('2026-12-17'));

    const list = screen.getByRole('list', { name: '고른 날짜 3일' });
    expect(
      within(list)
        .getAllByRole('listitem')
        .map((item) => item.textContent),
    ).toEqual([
      expect.stringContaining('12/14 월'),
      expect.stringContaining('12/17 목'),
      expect.stringContaining('12/20 일'),
    ]);

    await user.click(day('2026-12-17'));

    expect(screen.getByRole('list', { name: '고른 날짜 2일' })).toBeVisible();
    expect(day('2026-12-17')).toHaveAttribute('aria-pressed', 'false');
  });

  it('[JOB-01] Given 고른 날짜 목록의 "{날짜} 빼기", When 누름, Then 그 날짜가 고른 날짜 목록에서 빠지고 개수가 줄어든다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={['2026-12-14', '2026-12-17']} />);
    expect(screen.getByRole('list', { name: '고른 날짜 2일' })).toBeVisible();

    await user.click(removeButton('2026-12-14'));

    expect(screen.queryByRole('button', { name: '12월 14일 월요일 빼기' })).not.toBeInTheDocument();
    expect(removeButton('2026-12-17')).toBeVisible();
    expect(screen.getByRole('list', { name: '고른 날짜 1일' })).toBeVisible();
  });

  it('(ID 없음) Given 저장된 작업일이 다음 달뿐, When 렌더, Then 첫 저장 날짜가 든 5주가 열려 있다', () => {
    render(<Harness initial={['2027-01-25']} />);

    expect(day('2027-01-20')).toBeVisible();
  });
});
