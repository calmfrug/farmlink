import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { DateSlotPicker } from './DateSlotPicker';

const slots = [
  { workDate: '2026-12-15', remaining: 2, acceptedCount: 1 },
  { workDate: '2026-12-16', remaining: 0, acceptedCount: 3 },
  { workDate: '2026-12-17', remaining: 3, acceptedCount: 0 },
];

describe('DateSlotPicker', () => {
  it('(ID 없음) Given 선택 모드와 마감 날짜 비활성, When 전체 선택, Then 고를 수 있는 날짜만 알린다', async () => {
    const onChange = vi.fn();
    render(
      <DateSlotPicker
        label="지원할 날짜"
        dateSlots={slots}
        headcount={3}
        selection={{ selected: [], onChange, disableFull: true }}
      />,
    );

    expect(
      screen.getByRole('checkbox', { name: /12\/16 모집 3명 · 수락 3명 \(마감\)/ }),
    ).toHaveAttribute('aria-disabled', 'true');

    await userEvent.click(screen.getByRole('button', { name: '전체 선택' }));

    expect(onChange).toHaveBeenCalledWith(['2026-12-15', '2026-12-17']);
  });

  it('(ID 없음) Given 선택 모드, When 날짜 체크, Then 날짜순 목록을 알린다', async () => {
    const onChange = vi.fn();
    render(
      <DateSlotPicker
        label="지원할 날짜"
        dateSlots={slots}
        headcount={3}
        selection={{ selected: ['2026-12-17'], onChange }}
      />,
    );

    await userEvent.click(screen.getByRole('checkbox', { name: /12\/15 모집 3명 · 수락 1명/ }));

    expect(onChange).toHaveBeenCalledWith(['2026-12-15', '2026-12-17']);
  });
});
