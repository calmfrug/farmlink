import { afterEach, describe, expect, it, vi } from 'vitest';
import { LANDING_PHOTO } from './pages/home/landingPhotoSource';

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

function photoLinks() {
  return document.head.querySelectorAll<HTMLLinkElement>('link[rel="preload"]');
}

describe('startFirstScreen', () => {
  afterEach(() => {
    document.head.replaceChildren();
    window.history.replaceState(null, '', '/');
    loadJobs.mockClear();
  });

  it('(ID 없음) Given 랜딩 주소, When 시작, Then 화면의 사진과 같은 후보를 미리 받고 공고 화면은 받지 않는다', async () => {
    await startAt('/');

    const links = photoLinks();
    expect(links).toHaveLength(1);
    expect(links[0]).toMatchObject({
      as: 'image',
      type: 'image/avif',
      imageSrcset: LANDING_PHOTO.srcSet,
      imageSizes: LANDING_PHOTO.sizes,
    });
    expect(loadJobs).not.toHaveBeenCalled();
  });

  it('[JOB-03] Given 공고 목록 주소, When 시작, Then 공고 화면을 미리 받고 사진은 받지 않는다', async () => {
    await startAt('/jobs?regionCode=47');

    expect(loadJobs).toHaveBeenCalledOnce();
    expect(photoLinks()).toHaveLength(0);
  });

  it('(ID 없음) Given 다른 주소, When 시작, Then 아무것도 미리 받지 않는다', async () => {
    await startAt('/login');

    expect(loadJobs).not.toHaveBeenCalled();
    expect(photoLinks()).toHaveLength(0);
  });
});
