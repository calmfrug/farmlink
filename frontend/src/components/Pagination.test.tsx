import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { Pagination } from './Pagination';

function buttonNames(nav: HTMLElement): (string | null)[] {
  return within(nav)
    .getAllByRole('button')
    .map((button) => button.getAttribute('aria-label'));
}

describe('Pagination', () => {
  it.each([
    [7, ['이전', '1', '2', '3', '4', '5'], '5'],
    [0, ['1', '2', '3', '4', '5', '다음'], '1'],
  ])(
    '(ID 없음) Given totalPages 5에 page %i, When 렌더, Then page를 1..5로 묶은 번호 %j를 보이고 현재 번호는 %s다',
    (page, numbers, current) => {
      render(<Pagination page={page} totalPages={5} onChange={vi.fn()} />);
      const nav = screen.getByRole('navigation', { name: '페이지' });

      expect(buttonNames(nav)).toEqual(numbers);
      expect(within(nav).getByRole('button', { current: 'page' })).toHaveTextContent(current);
    },
  );
});

it('(ID 없음) Given totalPages 1에 page 2(마지막 페이지 너머), When 렌더, Then 번호 1만 보이고 현재 번호는 1이다 (5절 목록 URL)', () => {
  render(<Pagination page={2} totalPages={1} onChange={vi.fn()} />);
  const nav = screen.getByRole('navigation', { name: '페이지' });

  expect(buttonNames(nav)).toEqual(['1']);
  expect(within(nav).getByRole('button', { current: 'page' })).toHaveTextContent('1');
});

it.each([
  [1, 1],
  [0, 3],
])(
  '(ID 없음) Given totalPages %i에 page %i, When 렌더, Then 페이지 이동을 그리지 않는다 (5절 목록 URL)',
  (totalPages, page) => {
    render(<Pagination page={page} totalPages={totalPages} onChange={vi.fn()} />);

    expect(screen.queryByRole('navigation', { name: '페이지' })).not.toBeInTheDocument();
  },
);

it('(ID 없음) Given 5쪽 중 2쪽, When [다음]을 누름, Then onChange가 3으로 불리고 현재 쪽은 aria-current="page"다', async () => {
  const onChange = vi.fn();
  render(<Pagination page={2} totalPages={5} onChange={onChange} />);
  const nav = screen.getByRole('navigation', { name: '페이지' });

  expect(within(nav).getByRole('button', { current: 'page' })).toHaveTextContent('2');

  await userEvent.click(within(nav).getByRole('button', { name: '다음' }));

  expect(onChange).toHaveBeenCalledWith(3);
});
