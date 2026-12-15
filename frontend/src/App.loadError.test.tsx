import { render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { queryClient } from './api/queryClient';
import App from './App';
import { stubSession } from './testing/session';

vi.mock('./pages/jobs/JobSearchPage', () => {
  throw new Error('화면 파일을 받지 못함');
});

describe('App 화면 파일 실패', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    queryClient.clear();
    window.history.pushState({}, '', '/');
  });

  it('(ID 없음) Given /jobs 화면 파일을 받지 못함, When 앱 렌더, Then "화면을 불러오지 못했어요."와 [새로고침]이 보인다', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => undefined);
    window.history.pushState({}, '', '/jobs');
    stubSession('guest');

    render(<App />);

    expect(await screen.findByRole('heading', { name: '화면을 불러오지 못했어요.' })).toBeVisible();
    expect(screen.getByRole('button', { name: '새로고침' })).toBeVisible();
  });
});
