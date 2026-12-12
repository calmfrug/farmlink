import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { GlassSegmented } from './GlassSegmented';

describe('GlassSegmented', () => {
  it('(ID 없음) Given 세그먼트, When 렌더와 다른 항목 클릭, Then 선택 항목만 aria-pressed="true"이고 고른 값을 알린다', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <GlassSegmented
        label="정산 구분"
        options={[
          { value: 'worker', label: '작업자' },
          { value: 'poster', label: '구인자' },
        ]}
        value="worker"
        onChange={onChange}
      />,
    );

    expect(screen.getByRole('button', { name: '작업자' })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('button', { name: '구인자' })).toHaveAttribute('aria-pressed', 'false');

    await user.click(screen.getByRole('button', { name: '구인자' }));

    expect(onChange).toHaveBeenCalledWith('poster');
  });
});
