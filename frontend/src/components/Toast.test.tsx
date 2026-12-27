import { act, fireEvent, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AstryxProviders } from '../routes/AstryxProviders';
import { stubScreen } from '../testing/media';
import { ToastProvider, useToast, type ToastApi } from './Toast';

function renderToasts() {
  const captured: { api: ToastApi | null } = { api: null };
  function Capture() {
    captured.api = useToast();
    return null;
  }
  render(
    <AstryxProviders>
      <ToastProvider>
        <Capture />
      </ToastProvider>
    </AstryxProviders>,
  );
  return (message: string, tone?: 'success' | 'error') => {
    act(() => captured.api?.show(message, tone));
  };
}

describe('토스트', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  it('(ID 없음) Given 결과 알림 두 개를 연달아 띄움, When 첫 알림이 닫힘, Then 두 번째 알림이 그 뒤에 보인다', () => {
    const show = renderToasts();
    show('첫째');
    show('둘째');

    expect(screen.getByText('첫째')).toBeVisible();
    expect(screen.queryByText('둘째')).not.toBeInTheDocument();

    act(() => {
      vi.advanceTimersByTime(3_000);
    });
    expect(screen.getByText('첫째')).toBeVisible();
    expect(screen.queryByText('둘째')).not.toBeInTheDocument();

    act(() => {
      vi.advanceTimersByTime(2_000);
    });
    expect(screen.queryByText('첫째')).not.toBeInTheDocument();
    expect(screen.getByText('둘째')).toBeVisible();
  });

  it('(ID 없음) Given 좁은 화면, When 결과 알림을 띄움, Then 아래 메뉴 위에 보이고 넓은 화면에서는 기본 위치다', () => {
    const screenSize = stubScreen(true);
    const show = renderToasts();
    show('저장했어요');

    expect(screen.getByText('저장했어요').closest('[style*="bottom: 74px"]')).not.toBeNull();

    screenSize.resize(false);
    expect(screen.getByText('저장했어요').closest('[style*="bottom: 74px"]')).toBeNull();
  });

  it('(ID 없음) Given 결과 알림, When 포인터를 올리고 4초가 지남, Then 닫히지 않는다', () => {
    const show = renderToasts();
    show('수락했습니다.');

    act(() => {
      vi.advanceTimersByTime(100);
    });
    fireEvent.mouseEnter(screen.getByText('수락했습니다.'));
    act(() => {
      vi.advanceTimersByTime(5_000);
    });

    expect(screen.getByText('수락했습니다.')).toBeVisible();
  });

  it('(ID 없음) Given 토스트 하나, When [닫기] 클릭, Then 시간이 지나기 전에 닫힌다', () => {
    const show = renderToasts();
    show('저장했어요');

    fireEvent.click(screen.getByRole('button', { name: '알림 닫기' }));
    act(() => {
      vi.advanceTimersByTime(1_000);
    });

    expect(screen.queryByText('저장했어요')).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 성공 토스트와 오류 토스트, When 각각 띄움, Then 서로 다른 Astryx 종류로 그려진다', () => {
    const show = renderToasts();
    show('저장했어요', 'success');
    const success = screen.getByText('저장했어요').closest('[data-type]');
    act(() => {
      vi.advanceTimersByTime(5_000);
    });
    show('저장하지 못했어요', 'error');
    const failure = screen.getByText('저장하지 못했어요').closest('[data-type]');

    expect(success?.getAttribute('data-type')).toBe('info');
    expect(failure?.getAttribute('data-type')).toBe('error');
  });
});
