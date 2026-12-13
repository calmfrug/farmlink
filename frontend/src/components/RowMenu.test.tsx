import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { RowMenu } from './RowMenu';

describe('RowMenu', () => {
  it('(ID 없음) Given 행 "더보기", When 누름, Then 항목이 menuitem으로 보이고, When Esc, Then 닫히고 포커스가 "더보기"로 돌아간다', async () => {
    const user = userEvent.setup();
    const onReport = vi.fn();
    render(<RowMenu items={[{ label: '신고하기', onSelect: onReport }]} />);
    const more = screen.getByRole('button', { name: '더보기' });

    await user.click(more);

    expect(screen.getByRole('menuitem', { name: '신고하기' })).toBeVisible();
    expect(more).toHaveAttribute('aria-expanded', 'true');

    await user.keyboard('{Escape}');

    expect(more).toHaveAttribute('aria-expanded', 'false');
    expect(more).toHaveFocus();
    expect(onReport).not.toHaveBeenCalled();
  });

  it('(ID 없음) Given 열린 행 메뉴, When 항목을 고름, Then 그 항목의 동작이 불리고 메뉴가 닫힌다', async () => {
    const user = userEvent.setup();
    const onReport = vi.fn();
    render(<RowMenu items={[{ label: '신고하기', onSelect: onReport }]} />);

    await user.click(screen.getByRole('button', { name: '더보기' }));
    await user.click(screen.getByRole('menuitem', { name: '신고하기' }));

    expect(onReport).toHaveBeenCalledTimes(1);
    expect(screen.getByRole('button', { name: '더보기' })).toHaveAttribute(
      'aria-expanded',
      'false',
    );
  });

  it('(ID 없음) Given 항목이 없는 행 메뉴, When 렌더, Then "더보기"를 그리지 않는다', () => {
    render(<RowMenu items={[]} />);

    expect(screen.queryByRole('button', { name: '더보기' })).not.toBeInTheDocument();
  });
});
