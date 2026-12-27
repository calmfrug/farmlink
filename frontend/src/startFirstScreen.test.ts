import { afterEach, describe, expect, it, vi } from 'vitest';

const loadJobs = vi.hoisted(() => vi.fn());
vi.mock('./pages/jobs', () => {
  loadJobs();
  return {};
});

async function startAt(pathname: string) {
  window.history.replaceState(null, '', pathname);
  vi.resetModules();
  await import('./startFirstScreen');
  await vi.dynamicImportSettled();
}

describe('startFirstScreen', () => {
  afterEach(() => {
    window.history.replaceState(null, '', '/');
    loadJobs.mockClear();
  });

  it('[JOB-03] Given 공고 목록 주소, When 시작, Then 공고 화면을 미리 받는다', async () => {
    await startAt('/jobs?regionCode=47');

    expect(loadJobs).toHaveBeenCalledOnce();
  });

  it('(ID 없음) Given 다른 주소, When 시작, Then 공고 화면을 미리 받지 않는다', async () => {
    await startAt('/');
    await startAt('/login');

    expect(loadJobs).not.toHaveBeenCalled();
  });
});
