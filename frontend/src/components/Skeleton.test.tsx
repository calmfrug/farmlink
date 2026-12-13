import { act, render, screen } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { SkeletonRows } from './Skeleton';

describe('SkeletonRows', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('(ID 없음) Given 1초 안에 끝나는 조회, When 렌더, Then Skeleton이 한 번도 보이지 않는다', () => {
    const { unmount } = render(<SkeletonRows />);

    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    act(() => {
      vi.advanceTimersByTime(999);
    });
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    unmount();
    act(() => {
      vi.advanceTimersByTime(5000);
    });
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
  });

  it('(ID 없음) Given 1초 넘게 걸리는 조회, When 1초가 지남, Then Skeleton이 보인다', () => {
    render(<SkeletonRows />);

    act(() => {
      vi.advanceTimersByTime(1000);
    });

    expect(screen.getByRole('status', { name: '불러오는 중' })).toBeVisible();
  });
});
