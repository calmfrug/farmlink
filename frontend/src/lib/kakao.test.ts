import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const KEY = 'test-kakao-key';

function scripts(): HTMLScriptElement[] {
  return [...document.head.querySelectorAll<HTMLScriptElement>('script')];
}

describe('loadKakaoMaps', () => {
  beforeEach(() => {
    vi.resetModules();
    vi.stubEnv('VITE_KAKAO_MAP_KEY', KEY);
    document.head.replaceChildren();
  });

  afterEach(() => {
    vi.unstubAllEnvs();
    vi.useRealTimers();
    Reflect.deleteProperty(globalThis, 'kakao');
  });

  it('[JOB-08] Given loadKakaoMaps를 두 번 부름, When 스크립트가 로드됨, Then <script>는 하나이고 src에 appkey·libraries=services·autoload=false가 있으며 두 호출이 같은 결과로 이행한다', async () => {
    const { loadKakaoMaps } = await import('./kakao');
    const sdk = { maps: { load: (callback: () => void) => callback() } };

    const first = loadKakaoMaps();
    const second = loadKakaoMaps();
    Object.assign(globalThis, { kakao: sdk });
    scripts()[0]?.dispatchEvent(new Event('load'));

    expect(await first).toBe(sdk);
    expect(await second).toBe(sdk);
    expect(scripts()).toHaveLength(1);
    const src = scripts()[0]?.src ?? '';
    expect(src).toContain(`appkey=${KEY}`);
    expect(src).toContain('libraries=services');
    expect(src).toContain('autoload=false');
  });

  it('[JOB-08] Given 스크립트 로드 오류, When loadKakaoMaps가 거부된 뒤 다시 부름, Then 새 <script>를 넣어 다시 시도한다', async () => {
    const { loadKakaoMaps } = await import('./kakao');

    const failed = loadKakaoMaps();
    scripts()[0]?.dispatchEvent(new Event('error'));
    await expect(failed).rejects.toBeInstanceOf(Error);
    const retried = loadKakaoMaps();

    expect(scripts()).toHaveLength(2);
    const sdk = { maps: { load: (callback: () => void) => callback() } };
    Object.assign(globalThis, { kakao: sdk });
    scripts()[1]?.dispatchEvent(new Event('load'));
    expect(await retried).toBe(sdk);
  });

  it('[JOB-08] Given 스크립트만 받고 본체를 받지 못함, When 15초가 지남, Then 거부되고 SDK가 남긴 전역이 지워지며 다시 부르면 이행한다', async () => {
    vi.useFakeTimers();
    const { loadKakaoMaps } = await import('./kakao');
    const failed = vi.fn();
    loadKakaoMaps().catch(failed);
    const stuck = { maps: { load: () => {} } };
    Object.assign(globalThis, { kakao: stuck, daum: stuck });
    scripts()[0]?.dispatchEvent(new Event('load'));

    await vi.advanceTimersByTimeAsync(14_999);
    expect(failed).not.toHaveBeenCalled();
    await vi.advanceTimersByTimeAsync(1);
    expect(failed).toHaveBeenCalledTimes(1);

    expect(globalThis).not.toHaveProperty('kakao');
    expect(globalThis).not.toHaveProperty('daum');
    const retried = loadKakaoMaps();
    expect(scripts()).toHaveLength(2);
    const sdk = { maps: { load: (callback: () => void) => callback() } };
    Object.assign(globalThis, { kakao: sdk });
    scripts()[1]?.dispatchEvent(new Event('load'));
    expect(await retried).toBe(sdk);

    const load = vi.spyOn(sdk.maps, 'load');
    scripts()[0]?.dispatchEvent(new Event('load'));
    expect(load).not.toHaveBeenCalled();
  });
});
