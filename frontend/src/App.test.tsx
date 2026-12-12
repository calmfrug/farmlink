import { render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { setNavigator } from './api/client';
import App from './App';
import { stubSession, urlOf } from './testing/session';

describe('App', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('(ID 없음) Given 앱 시작 때 GET /api/members/me가 401, When 앱 렌더, Then 이동하지 않고 비로그인 상태다', async () => {
    const navigate = vi.fn();
    setNavigator(navigate);
    const fetchMock = stubSession('guest');

    render(<App />);

    expect(await screen.findByRole('link', { name: '로그인' })).toBeVisible();
    expect(navigate).not.toHaveBeenCalled();
    expect(fetchMock.mock.calls.map(([input]) => urlOf(input))).toEqual([
      '/api/auth/csrf',
      '/api/members/me',
    ]);
  });
});
