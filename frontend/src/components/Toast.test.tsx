import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ToastProvider, useToast, type ToastApi } from './Toast';

function renderToasts() {
  const captured: { api: ToastApi | null } = { api: null };
  function Capture() {
    captured.api = useToast();
    return null;
  }
  render(
    <ToastProvider>
      <Capture />
    </ToastProvider>,
  );
  return (message: string) => {
    act(() => captured.api?.show(message));
  };
}

describe('토스트', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('(ID 없음) Given 토스트를 한도보다 하나 더 띄움, When 렌더, Then 가장 오래된 것이 닫힌다', () => {
    const show = renderToasts();

    ['첫째', '둘째', '셋째', '넷째'].forEach(show);

    expect(screen.queryByText('첫째')).not.toBeInTheDocument();
    expect(screen.getByText('둘째')).toBeVisible();
    expect(screen.getByText('넷째')).toBeVisible();
    expect(screen.getAllByRole('button', { name: '닫기' })).toHaveLength(3);
  });

  it('(ID 없음) Given 토스트 하나, When 자동 닫힘 시간(5초)이 지나면, Then 닫힌다', () => {
    const show = renderToasts();
    show('수락했습니다.');

    act(() => {
      vi.advanceTimersByTime(4_999);
    });
    expect(screen.getByText('수락했습니다.')).toBeVisible();

    act(() => {
      vi.advanceTimersByTime(1);
    });
    expect(screen.queryByText('수락했습니다.')).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 토스트 하나, When [닫기] 클릭, Then 시간이 지나기 전에 닫힌다', async () => {
    const user = userEvent.setup({ advanceTimers: (ms) => vi.advanceTimersByTime(ms) });
    const show = renderToasts();
    show('저장했습니다.');

    await user.click(screen.getByRole('button', { name: '닫기' }));

    expect(screen.queryByText('저장했습니다.')).not.toBeInTheDocument();
  });
});
