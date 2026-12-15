import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { describe, expect, it } from 'vitest';
import { StarRating } from './StarRating';

function Harness({ initial = 0, disabled = false }: { initial?: number; disabled?: boolean }) {
  const [value, setValue] = useState(initial);
  return <StarRating value={value} onChange={setValue} disabled={disabled} />;
}

function checked(): string | undefined {
  return ['1점', '2점', '3점', '4점', '5점'].find((name) =>
    screen.getByRole('radio', { name, checked: undefined }).matches(':checked'),
  );
}

describe('StarRating', () => {
  it('[REV-01] Given 별점 입력, When 렌더, Then radiogroup 안에 radio 5개가 있고 고른 값이 없다', () => {
    render(<Harness />);

    expect(screen.getByRole('radiogroup', { name: '별점' })).toBeVisible();
    expect(screen.getAllByRole('radio')).toHaveLength(5);
    expect(checked()).toBeUndefined();
  });

  it('[REV-01] Given 별을 클릭, When 렌더, Then 그 값이 선택된다', async () => {
    const user = userEvent.setup();
    render(<Harness />);

    await user.click(screen.getByRole('radio', { name: '3점' }));

    expect(checked()).toBe('3점');
  });

  it('[REV-01] Given 별점 입력에 포커스, When 오른쪽 방향키, Then 선택 값이 하나 오른다. 왼쪽 방향키는 하나 내린다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={3} />);
    screen.getByRole('radio', { name: '3점' }).focus();

    await user.keyboard('{ArrowRight}');
    expect(checked()).toBe('4점');
    expect(screen.getByRole('radio', { name: '4점' })).toHaveFocus();

    await user.keyboard('{ArrowLeft}{ArrowLeft}');
    expect(checked()).toBe('2점');
  });

  it('[REV-01] Given 3점에서 세로 목록, When 아래쪽 방향키와 위쪽 방향키, Then 목록 아래 별로 내려가고 위 별로 올라간다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={3} />);
    screen.getByRole('radio', { name: '3점' }).focus();

    await user.keyboard('{ArrowDown}');
    expect(checked()).toBe('4점');
    expect(screen.getByRole('radio', { name: '4점' })).toHaveFocus();

    await user.keyboard('{ArrowUp}{ArrowUp}');
    expect(checked()).toBe('2점');
  });

  it('[REV-01] Given 5점과 1점, When 끝을 넘는 방향키, Then 값이 범위를 벗어나지 않는다', async () => {
    const user = userEvent.setup();
    render(<Harness initial={5} />);
    screen.getByRole('radio', { name: '5점' }).focus();

    await user.keyboard('{ArrowRight}');
    expect(checked()).toBe('5점');

    await user.keyboard('{ArrowLeft}{ArrowLeft}{ArrowLeft}{ArrowLeft}{ArrowLeft}');
    expect(checked()).toBe('1점');
  });

  it.each([
    ['ArrowRight', '2점'],
    ['ArrowDown', '2점'],
    ['ArrowLeft', '1점'],
    ['ArrowUp', '1점'],
  ])('[REV-01] Given 값 0에서 첫 별에 포커스, When %s, Then %s이다', async (key, expected) => {
    const user = userEvent.setup();
    render(<Harness />);
    await user.tab();

    await user.keyboard(`{${key}}`);

    expect(checked()).toBe(expected);
    expect(screen.getByRole('radio', { name: expected })).toHaveFocus();
  });

  it('[REV-01] Given 선택 없음, When Tab, Then 첫 별이 포커스를 받는다', async () => {
    const user = userEvent.setup();
    render(<Harness />);

    await user.tab();

    expect(screen.getByRole('radio', { name: '1점' })).toHaveFocus();
  });

  it('[REV-01] Given disabled, When 클릭, Then 값이 바뀌지 않는다', async () => {
    const user = userEvent.setup();
    render(<Harness disabled />);

    await user.click(screen.getByRole('radio', { name: '4점' }));

    expect(checked()).toBeUndefined();
  });
});
