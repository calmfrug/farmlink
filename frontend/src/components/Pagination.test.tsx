import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { AstryxProviders } from '../routes/AstryxProviders';
import { Pagination } from './Pagination';

function renderPagination(props: React.ComponentProps<typeof Pagination>) {
  return render(
    <AstryxProviders>
      <Pagination {...props} />
    </AstryxProviders>,
  );
}

function buttonNames(nav: HTMLElement): (string | null)[] {
  return within(nav)
    .getAllByRole('button')
    .map((button) => button.getAttribute('aria-label'));
}

const PREVIOUS = '이전 페이지로 이동';
const NEXT = '다음 페이지로 이동';
const numbered = (...pages: number[]) => pages.map((page) => `${page} 페이지로 이동`);

describe('Pagination', () => {
  it.each([
    [7, '5', NEXT],
    [0, '1', PREVIOUS],
  ])(
    '(ID 없음) Given totalPages 5에 page %i, When 렌더, Then page를 1..5로 묶은 번호를 보이고 현재 번호는 %s이며 %j는 비활성이다',
    (page, current, disabledButton) => {
      renderPagination({ page: page, totalPages: 5, onChange: vi.fn() });
      const nav = screen.getByRole('navigation', { name: '페이지' });

      expect(buttonNames(nav)).toEqual([PREVIOUS, ...numbered(1, 2, 3, 4, 5), NEXT]);
      expect(within(nav).getByRole('button', { name: disabledButton })).toHaveAttribute(
        'aria-disabled',
        'true',
      );
      expect(within(nav).getByRole('button', { current: 'page' })).toHaveTextContent(current);
    },
  );
});

it('(ID 없음) Given totalPages 1에 page 2(마지막 페이지 너머), When 렌더, Then 번호 1만 보이고 현재 번호는 1이다 (5절 목록 URL)', () => {
  renderPagination({ page: 2, totalPages: 1, onChange: vi.fn() });
  const nav = screen.getByRole('navigation', { name: '페이지' });

  expect(buttonNames(nav)).toEqual([PREVIOUS, ...numbered(1), NEXT]);
  expect(within(nav).getByRole('button', { current: 'page' })).toHaveTextContent('1');
});

it.each([
  [1, 1],
  [0, 3],
])(
  '(ID 없음) Given totalPages %i에 page %i, When 렌더, Then 페이지 이동을 그리지 않는다 (5절 목록 URL)',
  (totalPages, page) => {
    renderPagination({ page: page, totalPages: totalPages, onChange: vi.fn() });

    expect(screen.queryByRole('navigation', { name: '페이지' })).not.toBeInTheDocument();
  },
);

it('(ID 없음) Given 5쪽 중 2쪽, When [다음]을 누름, Then onChange가 3으로 불리고 현재 쪽은 aria-current="page"다', async () => {
  const onChange = vi.fn();
  renderPagination({ page: 2, totalPages: 5, onChange: onChange });
  const nav = screen.getByRole('navigation', { name: '페이지' });

  expect(within(nav).getByRole('button', { current: 'page' })).toHaveTextContent('2');

  await userEvent.click(within(nav).getByRole('button', { name: NEXT }));

  expect(onChange).toHaveBeenCalledWith(3);
});

it('(ID 없음) Given totalPages 5에 page 7(마지막 페이지 너머), When 현재 번호 5를 누름, Then onChange가 5로 불린다 (5절 목록 URL)', async () => {
  const onChange = vi.fn();
  renderPagination({ page: 7, totalPages: 5, onChange });
  const nav = screen.getByRole('navigation', { name: '페이지' });

  await userEvent.click(within(nav).getByRole('button', { current: 'page' }));

  expect(onChange).toHaveBeenCalledWith(5);
});

it('(ID 없음) Given 좁은 카드용 쪽 이동과 12쪽, When 렌더, Then 화살표 둘만 있고 다음을 누르면 4쪽으로 간다', async () => {
  const user = userEvent.setup();
  const onChange = vi.fn();
  renderPagination({ page: 3, totalPages: 12, isCompact: true, onChange });
  const nav = screen.getByRole('navigation', { name: '페이지' });

  expect(buttonNames(nav)).toEqual([PREVIOUS, NEXT]);
  expect(nav).toHaveTextContent('3');
  expect(nav).toHaveTextContent('12');
  await user.click(within(nav).getByRole('button', { name: NEXT }));
  expect(onChange).toHaveBeenCalledWith(4);
});

it('(ID 없음) Given 좁은 카드용 쪽 이동에서 마지막보다 큰 쪽, When 렌더, Then 번호로 돌아갈 수 있다', async () => {
  const user = userEvent.setup();
  const onChange = vi.fn();
  renderPagination({ page: 2, totalPages: 1, isCompact: true, onChange });

  await user.click(screen.getByRole('button', { name: '1 페이지로 이동' }));

  expect(onChange).toHaveBeenCalledWith(1);
});
