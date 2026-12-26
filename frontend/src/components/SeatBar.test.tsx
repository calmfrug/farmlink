import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { SeatBar } from './SeatBar';

function filledOf(bar: HTMLElement): number {
  return bar.querySelectorAll('.seat-filled').length;
}

describe('SeatBar', () => {
  it('(ID 없음) Given 4명 중 2명, When 렌더, Then 이름이 "4명 중 2명"이고 네 칸 중 두 칸이 찬다', () => {
    render(<SeatBar filled={2} total={4} />);

    const bar = screen.getByRole('img', { name: '4명 중 2명' });
    expect(bar.children).toHaveLength(4);
    expect(filledOf(bar)).toBe(2);
  });

  it.each([
    [0, 0],
    [1, 1],
    [49, 9],
    [50, 10],
  ])('(ID 없음) Given 50명 중 %i명, When 렌더, Then 열 칸 중 %i칸이 찬다', (filled, shown) => {
    render(<SeatBar filled={filled} total={50} />);

    const bar = screen.getByRole('img', { name: `50명 중 ${filled}명` });
    expect(bar.children).toHaveLength(10);
    expect(filledOf(bar)).toBe(shown);
  });
});
