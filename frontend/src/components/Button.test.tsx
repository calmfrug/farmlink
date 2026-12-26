import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { Button } from './Button';

describe('Button', () => {
  it('(ID 없음) Given 제출 중인 Button, When 렌더, Then 버튼이 비활성이고 aria-busy="true"이며 "처리 중..." 글자가 없다', () => {
    render(<Button pending>저장</Button>);

    const button = screen.getByRole('button', { name: '저장' });
    expect(button).toHaveAttribute('aria-disabled', 'true');
    expect(button).toHaveAttribute('aria-busy', 'true');
    expect(screen.queryByText('처리 중...')).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 제출 중이 아닌 Button, When 클릭, Then onClick이 불리고 aria-busy가 없다', async () => {
    const onClick = vi.fn();
    render(<Button onClick={onClick}>저장</Button>);

    const button = screen.getByRole('button', { name: '저장' });
    await userEvent.click(button);

    expect(onClick).toHaveBeenCalledTimes(1);
    expect(button).not.toHaveAttribute('aria-busy');
  });
});
