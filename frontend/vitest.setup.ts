import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach } from 'vitest';

// Vitest globals가 꺼져 있으면 Testing Library가 설정하지 못해 act 밖의 갱신에 경고가 나지 않는다.
Object.assign(globalThis, { IS_REACT_ACT_ENVIRONMENT: true });

Object.assign(URL, { createObjectURL: () => 'blob:jsdom', revokeObjectURL: () => {} });

class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}
Object.assign(globalThis, { ResizeObserver: ResizeObserverStub });

Object.assign(globalThis, {
  matchMedia: (query: string) => ({
    matches: false,
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }),
});

afterEach(() => {
  cleanup();
});
