import { act } from '@testing-library/react';
import { vi } from 'vitest';

type Listener = (event: { matches: boolean; media: string }) => void;

export function stubScreen(narrow: boolean): { resize: (narrow: boolean) => void } {
  let isNarrow = narrow;
  const listeners = new Set<Listener>();
  const matchesOf = (query: string) => isNarrow && query.includes('max-width');
  vi.stubGlobal('matchMedia', (query: string) => ({
    get matches() {
      return matchesOf(query);
    },
    media: query,
    addEventListener: (_type: string, listener: Listener) => listeners.add(listener),
    removeEventListener: (_type: string, listener: Listener) => listeners.delete(listener),
  }));
  return {
    resize(next) {
      isNarrow = next;
      act(() => {
        for (const listener of listeners) {
          listener({ matches: next, media: '(max-width: 820px)' });
        }
      });
    },
  };
}
