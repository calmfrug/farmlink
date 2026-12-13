import { act, fireEvent, render, screen } from '@testing-library/react';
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

  it('(ID 없음) Given 결과 알림 두 개를 연달아 띄움, When 첫 알림이 4초 뒤 닫힘, Then 두 번째 알림이 그 뒤에 보인다', () => {
    const show = renderToasts();
    show('첫째');
    show('둘째');

    expect(screen.getByText('첫째')).toBeVisible();
    expect(screen.queryByText('둘째')).not.toBeInTheDocument();

    act(() => {
      vi.advanceTimersByTime(4_000);
    });
    expect(screen.queryByText('둘째')).not.toBeInTheDocument();

    act(() => {
      vi.advanceTimersByTime(1_000);
    });
    expect(screen.queryByText('첫째')).not.toBeInTheDocument();
    expect(screen.getByText('둘째')).toBeVisible();
  });

  it('(ID 없음) Given 결과 알림, When 포인터를 올리고 4초가 지남, Then 닫히지 않는다', () => {
    const show = renderToasts();
    show('수락했습니다.');

    fireEvent.pointerEnter(screen.getByText('수락했습니다.'));
    act(() => {
      vi.advanceTimersByTime(4_500);
    });
    act(() => {
      vi.advanceTimersByTime(1_000);
    });

    expect(screen.getByText('수락했습니다.')).toBeVisible();
  });

  it('(ID 없음) Given 토스트 하나, When [닫기] 클릭, Then 시간이 지나기 전에 닫힌다', () => {
    const show = renderToasts();
    show('저장했습니다.');

    fireEvent.click(screen.getByRole('button', { name: '닫기' }));
    act(() => {
      vi.advanceTimersByTime(200);
    });

    expect(screen.queryByText('저장했습니다.')).not.toBeInTheDocument();
  });
});
