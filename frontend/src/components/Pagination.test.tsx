import { render, screen, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { Pagination } from './Pagination';

describe('Pagination', () => {
  it.each([
    [7, ['3', '4', '5'], '5'],
    [0, ['1', '2', '3'], '1'],
  ])(
    '(ID 없음) Given totalPages 5에 page %i, When 렌더, Then page를 1..5로 묶은 번호 %j를 보이고 현재 번호는 %s다',
    (page, numbers, current) => {
      render(<Pagination page={page} totalPages={5} onChange={vi.fn()} />);
      const nav = screen.getByRole('navigation', { name: '페이지' });

      expect(
        within(nav)
          .getAllByRole('button')
          .map((button) => button.textContent),
      ).toEqual(['이전', ...numbers, '다음']);
      expect(within(nav).getByRole('button', { current: 'page' })).toHaveTextContent(current);
    },
  );
});
