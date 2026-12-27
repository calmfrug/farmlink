import { screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { renderAt } from '../testing/session';
import { AppRoutes } from './AppRoutes';

describe('AppRoutes 화면 받기', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('[JOB-03] Given 아직 받지 않은 화면, When /jobs 진입, Then 화면이 뜰 때까지만 푸터를 숨길 표시가 있다', async () => {
    renderAt({ path: '/jobs', session: 'guest', routes: <AppRoutes /> });

    const main = screen.getByRole('main');
    expect(main.querySelector('.screen-loading')).toBeInTheDocument();

    expect(await screen.findByRole('region', { name: '공고 목록' })).toBeVisible();
    expect(main.querySelector('.screen-loading')).toBeNull();
  });
});
