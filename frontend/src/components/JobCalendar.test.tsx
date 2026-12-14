import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { dateButton } from '../testing/calendar';
import { JobCalendar } from './JobCalendar';

function Harness({ initial }: { initial: string[] }) {
  const [dates, setDates] = useState(initial);
  return <JobCalendar selected={dates} onChange={setDates} />;
}

const day = dateButton;

function monthHeader(): HTMLElement {
  const header = screen
    .getAllByRole('button')
    .find((button) => button.getAttribute('aria-controls')?.endsWith('-wheel'));
  if (header === undefined) {
    throw new Error('연월 머리글이 없습니다.');
  }
  return header;
}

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

    await user.click(screen.getByRole('button', { name: '다음 달' }));
    await user.click(screen.getByRole('button', { name: '다음 달' }));

    expect(day('2027-02-10')).not.toHaveAttribute('aria-disabled');
    expect(day('2027-02-11')).toHaveAttribute('aria-disabled', 'true');
    await user.click(day('2027-02-10'));
    expect(day('2027-02-10')).toHaveAttribute('data-selected');
  });

  it('[JOB-01] (E-08) Given 최대 개수(PRD 6절)만큼 선택, When 렌더, Then 선택하지 않은 날짜가 모두 비활성이다. 하나를 [x]로 빼면 다시 고를 수 있다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={decemberDates(13, 26)} />);

    for (const iso of decemberDates(27, 31)) {
      expect(day(iso)).toHaveAttribute('aria-disabled', 'true');
    }
    expect(day('2026-12-26')).not.toHaveAttribute('aria-disabled');

    await user.click(screen.getByRole('button', { name: '2026-12-13 빼기' }));

    for (const iso of decemberDates(27, 31)) {
      expect(day(iso)).not.toHaveAttribute('aria-disabled');
    }
  });

  it('[JOB-01] Given 달력, When 연월 머리글을 누름, Then 연도와 월 휠이 보이고 다시 누르면 날짜 칸이 돌아온다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={[]} />);

    await user.click(monthHeader());

    expect(screen.getByLabelText('연도')).toBeInTheDocument();
    expect(screen.getByLabelText('월')).toBeInTheDocument();

    await user.click(monthHeader());

    expect(screen.queryByLabelText('연도')).not.toBeInTheDocument();
    expect(day('2026-12-13')).toBeVisible();
  });

  it('[JOB-01] Given 오늘이 선택 불가, When 렌더, Then 오늘만 data-today이고 선택 불가 날짜는 모두 aria-disabled다', () => {
    render(<Harness initial={[]} />);

    expect(day('2026-12-12')).toHaveAttribute('data-today');
    expect(day('2026-12-12')).toHaveAttribute('aria-disabled', 'true');
    expect(day('2026-12-13')).not.toHaveAttribute('data-today');
  });

  it('[JOB-01] Given 날짜 3개 선택, When 렌더, Then 오른쪽 목록에 날짜 3개와 [x]가 보인다', () => {
    render(<Harness initial={['2026-12-15', '2026-12-13', '2026-12-20']} />);

    const list = screen.getByRole('list', { name: '선택한 날짜 (3)' });
    expect(
      within(list)
        .getAllByRole('listitem')
        .map((item) => item.textContent),
    ).toEqual([
      expect.stringContaining('2026-12-13'),
      expect.stringContaining('2026-12-15'),
      expect.stringContaining('2026-12-20'),
    ]);
    expect(
      within(list)
        .getAllByRole('button')
        .map((button) => button.getAttribute('aria-label')),
    ).toEqual(['2026-12-13 빼기', '2026-12-15 빼기', '2026-12-20 빼기']);
  });

  it('[JOB-01] Given 달력, When 날짜 셋을 누름, Then 목록이 "선택한 날짜 (3)"이고 날짜순이며 한 날짜를 다시 누르면 빠진다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={[]} />);

    await user.click(day('2026-12-20'));
    await user.click(day('2026-12-14'));
    await user.click(day('2026-12-17'));

    const list = screen.getByRole('list', { name: '선택한 날짜 (3)' });
    expect(
      within(list)
        .getAllByRole('listitem')
        .map((item) => item.textContent),
    ).toEqual([
      expect.stringContaining('2026-12-14'),
      expect.stringContaining('2026-12-17'),
      expect.stringContaining('2026-12-20'),
    ]);

    await user.click(day('2026-12-17'));

    expect(screen.getByRole('list', { name: '선택한 날짜 (2)' })).toBeVisible();
    expect(day('2026-12-17')).not.toHaveAttribute('data-selected');
  });

  it('[JOB-01] Given 고른 날짜 목록의 "{날짜} 빼기", When 누름, Then 그 날짜가 목록과 달력 선택에서 빠진다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={['2026-12-14', '2026-12-17']} />);
    expect(day('2026-12-14')).toHaveAttribute('data-selected');

    await user.click(screen.getByRole('button', { name: '2026-12-14 빼기' }));

    expect(screen.queryByRole('button', { name: '2026-12-14 빼기' })).not.toBeInTheDocument();
    expect(day('2026-12-14')).not.toHaveAttribute('data-selected');
    expect(day('2026-12-17')).toHaveAttribute('data-selected');
  });
});
