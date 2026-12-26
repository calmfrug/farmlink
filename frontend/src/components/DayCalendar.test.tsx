import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { DayPickerProps } from './DayButton';
import { DayCalendar } from './DayCalendar';
import { DayStrip } from './DayStrip';

const COUNTS = { '2026-12-28': 5, '2027-01-02': 2 };

function Picker({
  as: Part,
  initial = '2026-12-28',
  counts = COUNTS,
}: {
  as: (props: DayPickerProps) => React.ReactNode;
  initial?: string;
  counts?: DayPickerProps['counts'] | null;
}) {
  const [date, setDate] = useState(initial);
  return (
    <>
      <Part selected={date} counts={counts ?? undefined} onChange={setDate} />
      <button type="button" onClick={() => setDate('2027-02-10')}>
        2월로
      </button>
    </>
  );
}

function stubMotion(reduced: boolean) {
  vi.stubGlobal('matchMedia', (query: string) => ({ matches: reduced, media: query }));
  const start = vi.fn((update: () => void) => update());
  Object.assign(document, { startViewTransition: start });
  return start;
}

describe('달력과 날짜 줄', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-26T03:00:00Z'));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
    Reflect.deleteProperty(document, 'startViewTransition');
  });

  it('(ID 없음) Given 달력, When 다음을 누름, Then 월 이름이 바뀌고 이전을 누르면 돌아온다', async () => {
    const user = userEvent.setup();
    render(<Picker as={DayCalendar} />);
    expect(screen.getByText('12월~1월')).toBeVisible();
    expect(screen.getByRole('button', { name: '이전 5주' })).toHaveAttribute(
      'aria-disabled',
      'true',
    );

    await user.click(screen.getByRole('button', { name: '다음 5주' }));

    expect(screen.getByText('1월~2월')).toBeVisible();
    expect(screen.getByRole('button', { name: '1월 24일 일요일, 일자리 0개' })).toBeEnabled();

    await user.click(screen.getByRole('button', { name: '이전 5주' }));
    expect(screen.getByText('12월~1월')).toBeVisible();
  });

  it('(ID 없음) Given 오늘이 12월 26일, When 달력 렌더, Then 앞선 날짜는 누를 수 없고 날짜의 이름에 요일과 일자리 수가 있다', () => {
    render(<Picker as={DayCalendar} />);

    expect(screen.getByRole('button', { name: '12월 25일 금요일, 일자리 0개' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '12월 26일 토요일, 일자리 0개' })).toBeEnabled();
    expect(screen.getByRole('button', { name: '12월 28일 월요일, 일자리 5개' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
  });

  it('(ID 없음) Given 일자리 수를 모름, When 달력 렌더, Then 날짜의 이름에 수가 없다', () => {
    render(<Picker as={DayCalendar} counts={null} />);

    expect(screen.getByRole('button', { name: '12월 28일 월요일' })).toBeEnabled();
  });

  it('(ID 없음) Given 고른 날짜가 보이는 5주 밖으로 바뀜, When 렌더, Then 그 날짜가 있는 5주를 연다', async () => {
    const user = userEvent.setup();
    render(<Picker as={DayCalendar} />);

    await user.click(screen.getByRole('button', { name: '2월로' }));

    expect(screen.getByRole('button', { name: '2월 10일 수요일, 일자리 0개' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
  });

  it('(ID 없음) Given 날짜 줄, When 렌더, Then 오늘부터 14일이고 누르면 고른 날짜가 바뀐다', async () => {
    const user = userEvent.setup();
    render(<Picker as={DayStrip} />);

    const strip = screen.getByRole('group', { name: '작업일' });
    expect(strip.querySelectorAll('button')).toHaveLength(14);
    expect(screen.getByRole('button', { name: '12월 26일 토요일, 일자리 0개' })).toHaveTextContent(
      '오늘',
    );

    const day = screen.getByRole('button', { name: '1월 2일 토요일, 일자리 2개' });
    await user.click(day);
    expect(day).toHaveAttribute('aria-pressed', 'true');
  });

  it.each([
    [true, 0],
    [false, 1],
  ])(
    '(ID 없음) Given 움직임 줄이기 %s, When 날짜를 바꿈, Then View Transition을 %i번 쓰고 날짜는 바뀐다',
    async (reduced, times) => {
      const start = stubMotion(reduced);
      const user = userEvent.setup();
      render(<Picker as={DayCalendar} />);

      const day = screen.getByRole('button', { name: '1월 2일 토요일, 일자리 2개' });
      await user.click(day);

      expect(start).toHaveBeenCalledTimes(times);
      expect(day).toHaveAttribute('aria-pressed', 'true');
    },
  );
});
