import '@testing-library/jest-dom/vitest';
import { cleanup, configure } from '@testing-library/react';
import { afterEach } from 'vitest';

// Vitest globals가 꺼져 있으면 Testing Library가 설정하지 못해 act 밖의 갱신에 경고가 나지 않는다.
Object.assign(globalThis, { IS_REACT_ACT_ENVIRONMENT: true });

configure({ defaultIgnore: 'script, style, [data-astryx-live-region]' });

Object.assign(URL, { createObjectURL: () => 'blob:jsdom', revokeObjectURL: () => {} });

class DataTransferStub {
  private data = new Map<string, string>();
  files = null;
  items = {
    add: (value: unknown, type?: string) => {
      if (typeof value === 'string' && type !== undefined) {
        this.data.set(type, value);
      }
    },
  };
  get types(): string[] {
    return [...this.data.keys()];
  }
  setData(type: string, value: string): void {
    this.data.set(type, value);
  }
  getData(type: string): string {
    return this.data.get(type) ?? '';
  }
}
Object.assign(globalThis, { DataTransfer: DataTransferStub });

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

if (typeof HTMLDialogElement !== 'undefined') {
  HTMLDialogElement.prototype.showModal = function showModal() {
    this.setAttribute('open', '');
  };
  HTMLDialogElement.prototype.close = function close() {
    if (this.hasAttribute('open')) {
      this.removeAttribute('open');
      this.dispatchEvent(new Event('close'));
    }
  };

  Object.assign(Element.prototype, { getAnimations: () => [] });

  afterEach(() => {
    document.querySelectorAll('[data-astryx-live-region]').forEach((region) => region.remove());
  });

  Object.assign(HTMLElement.prototype, {
    showPopover(this: HTMLElement) {
      this.style.display = 'block';
    },
    hidePopover(this: HTMLElement) {
      this.style.display = 'none';
    },
  });
}

afterEach(() => {
  cleanup();
});
