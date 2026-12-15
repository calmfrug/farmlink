import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { Segmented } from './Segmented';

describe('Segmented', () => {
  it('(ID 없음) Given 세그먼트, When 렌더와 다른 항목 클릭, Then 선택 항목만 checked이고 고른 값을 알린다', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <Segmented
        label="정산 구분"
        options={[
          { value: 'worker', label: '작업자' },
          { value: 'poster', label: '구인자' },
        ]}
        value="worker"
        onChange={onChange}
      />,
    );

    expect(screen.getByRole('radiogroup', { name: '정산 구분' })).toBeVisible();
    expect(screen.getByRole('radio', { name: '작업자' })).toBeChecked();
    expect(screen.getByRole('radio', { name: '구인자' })).not.toBeChecked();

    await user.click(screen.getByRole('radio', { name: '구인자' }));

    expect(onChange).toHaveBeenCalledWith('poster');
  });

  it('(ID 없음) Given 선택된 항목, When 같은 항목을 다시 누름, Then 알리지 않는다', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();
    render(
      <Segmented
        label="정산 구분"
        options={[
          { value: 'worker', label: '작업자' },
          { value: 'poster', label: '구인자' },
        ]}
        value="worker"
        onChange={onChange}
      />,
    );

    await user.click(screen.getByRole('radio', { name: '작업자' }));

    expect(onChange).not.toHaveBeenCalled();
  });
});
