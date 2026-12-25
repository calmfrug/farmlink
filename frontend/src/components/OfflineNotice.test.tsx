import { onlineManager } from '@tanstack/react-query';
import { act, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../routes/AppRoutes';
import { renderAt } from '../testing/session';

const OFFLINE = '인터넷 연결이 끊겼어요. 다시 연결되면 이어서 불러와요.';

function visibleNotice(): HTMLElement | null {
  return screen.queryByText(OFFLINE, { ignore: '[data-astryx-live-region]' });
}

describe('연결 끊김 안내', () => {
  afterEach(() => {
    act(() => onlineManager.setOnline(true));
    vi.unstubAllGlobals();
  });

  it.each(['/', '/login'])(
    '(ID 없음) Given %s 화면, When 연결이 끊겼다가 다시 붙음, Then 안내가 보이고 보조기기에 알린 뒤 사라진다',
    async (path) => {
      renderAt({ path, session: 'guest', routes: <AppRoutes /> });
      await screen.findByRole('heading', { level: 1 });
      expect(visibleNotice()).toBeNull();

      act(() => onlineManager.setOnline(false));

      expect(visibleNotice()).toBeVisible();
      await waitFor(() =>
        expect(
          [...document.querySelectorAll('[data-astryx-live-region]')].map(
            (region) => region.textContent,
          ),
        ).toContain(OFFLINE),
      );

      act(() => onlineManager.setOnline(true));
      expect(visibleNotice()).toBeNull();
    },
  );
});
