import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { loadKakaoMaps } from '../../lib/kakao';
import { installKakaoFake } from '../../testing/kakaoFake';
import { KakaoMap } from './KakaoMap';

vi.mock('../../lib/kakao', () => ({ loadKakaoMaps: vi.fn() }));

const LOAD_FAILED = '지도를 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요.';

describe('KakaoMap', () => {
  beforeEach(() => {
    vi.mocked(loadKakaoMaps).mockReset();
  });

  it('[JOB-08] Given 지도가 있는 화면에서 SDK 로드 실패, When 그림, Then 오류 문구와 [다시 시도]가 보이고 [다시 시도] 뒤 로드에 성공하면 지도가 보인다', async () => {
    const user = userEvent.setup();
    vi.mocked(loadKakaoMaps).mockRejectedValueOnce(new Error('load failed'));
    render(<KakaoMap center={{ lat: 36.5, lng: 127.8 }} level={13} marker={null} readOnly />);

    expect(await screen.findByText(LOAD_FAILED)).toBeVisible();
    const fake = installKakaoFake();
    await user.click(screen.getByRole('button', { name: '다시 시도' }));

    expect(await screen.findByTestId('kakao-map')).toBeVisible();
    expect(screen.queryByText(LOAD_FAILED)).toBeNull();
    await waitFor(() => expect(fake.mapCount()).toBe(1));
  });

  it('[JOB-08] Given SDK를 불러오는 중, When 1초가 지나고 지도가 뜸, Then 그 전에는 Skeleton이 없고 1초 뒤 보이며 지도가 뜨면 사라진다', async () => {
    vi.useFakeTimers();
    try {
      let release: (sdk: typeof kakao) => void = () => {};
      vi.mocked(loadKakaoMaps).mockReturnValue(
        new Promise((resolve) => {
          release = resolve;
        }),
      );
      render(<KakaoMap center={{ lat: 36.5, lng: 127.8 }} level={13} marker={null} readOnly />);

      await act(() => vi.advanceTimersByTimeAsync(999));
      expect(screen.queryByRole('status', { name: '불러오는 중' })).toBeNull();
      await act(() => vi.advanceTimersByTimeAsync(1));
      expect(screen.getByRole('status', { name: '불러오는 중' })).toBeVisible();

      await act(async () => {
        release(installKakaoFake().kakao);
        await Promise.resolve();
      });
      expect(screen.queryByRole('status', { name: '불러오는 중' })).toBeNull();
    } finally {
      vi.useRealTimers();
    }
  });

  it('[JOB-08] Given SDK를 불러오는 중, When 로드가 실패함, Then Skeleton이 사라진다', async () => {
    vi.useFakeTimers();
    try {
      let fail: (error: Error) => void = () => {};
      vi.mocked(loadKakaoMaps).mockReturnValue(
        new Promise((_, reject) => {
          fail = reject;
        }),
      );
      render(<KakaoMap center={{ lat: 36.5, lng: 127.8 }} level={13} marker={null} readOnly />);
      await act(() => vi.advanceTimersByTimeAsync(1000));
      expect(screen.getByRole('status', { name: '불러오는 중' })).toBeVisible();

      await act(async () => {
        fail(new Error('load failed'));
        await Promise.resolve();
      });

      expect(screen.queryByRole('status', { name: '불러오는 중' })).toBeNull();
      expect(screen.getByText(LOAD_FAILED)).toBeVisible();
    } finally {
      vi.useRealTimers();
    }
  });

  it('[JOB-08] Given 읽기 전용 지도와 핀, When 지도를 누름, Then 핀이 움직이지 않고 onPick도 부르지 않는다', async () => {
    const fake = installKakaoFake();
    const onPick = vi.fn();
    render(
      <KakaoMap
        center={{ lat: 36.5, lng: 127.8 }}
        level={4}
        marker={{ lat: 36.5, lng: 127.8 }}
        onPick={onPick}
        readOnly
      />,
    );
    const pin = await screen.findByTestId('kakao-pin');

    fake.clickMap(35, 128);

    expect(pin).toHaveAttribute('data-lat', '36.5');
    expect(onPick).not.toHaveBeenCalled();
  });
});
