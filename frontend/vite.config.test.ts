// @vitest-environment node
import { describe, expect, it } from 'vitest';
import config from './vite.config';

describe('vite.config', () => {
  it('Given vite.config.ts, When server.proxy를 읽으면, Then /api/ 대상이 SCREENS 개발 서버의 주소다', () => {
    // 대상은 http://localhost:{backend 포트}다. 포트 값의 원본은 ARCHITECTURE 설정값이다.
    expect(config).toHaveProperty(['server', 'proxy'], {
      '/api/': { target: 'http://localhost:8080' },
    });
  });
});
