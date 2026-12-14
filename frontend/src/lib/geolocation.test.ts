import { afterEach, describe, expect, it } from 'vitest';
import { getCurrentPosition } from './geolocation';

afterEach(() => {
  Reflect.deleteProperty(navigator, 'geolocation');
});

describe('getCurrentPosition', () => {
  it('[JOB-08] Given 위치 요청, When getCurrentPosition을 부름, Then timeout 10초를 넘기고 시간 초과는 unavailable이다', async () => {
    let received: unknown;
    const request = (
      _success: unknown,
      failure: (error: { code: number }) => void,
      options: unknown,
    ) => {
      received = options;
      failure({ code: 3 });
    };
    Object.defineProperty(navigator, 'geolocation', {
      configurable: true,
      value: { getCurrentPosition: request },
    });

    await expect(getCurrentPosition()).rejects.toMatchObject({ reason: 'unavailable' });

    expect(received).toMatchObject({ timeout: 10_000 });
  });
});
