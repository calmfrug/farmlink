import { act } from '@testing-library/react';
import { useMemo, type RefObject } from 'react';
import { vi } from 'vitest';

export type Pulse = { element: HTMLElement | null; scale: number };

export const pulses: Pulse[] = [];
export const sets: Pulse[] = [];

export type Timer = 'hold' | 'back' | 'end';

const MAX_DELAY = 2 ** 31 - 1;

function timerOf(handler: { toString: () => string }): Timer | null {
  const stack = new Error().stack ?? '';
  if (!stack.includes('/src/lib/impact.ts')) {
    return null;
  }
  if (stack.includes('new Promise')) {
    return 'hold';
  }
  return handler.toString().includes('animate') ? 'back' : 'end';
}

export function pulsedElement(): HTMLElement {
  const element = pulses[0]?.element;
  if (element === null || element === undefined) {
    throw new Error('강조한 요소가 없습니다.');
  }
  return element;
}

export function useImpactAnimator(ref: RefObject<HTMLElement | null>) {
  return useMemo(
    () => ({
      animate: (target: { scale?: number }) => {
        if (target.scale !== undefined) {
          pulses.push({ element: ref.current, scale: target.scale });
        }
        return Promise.resolve();
      },
      set: (target: { scale?: number }) => {
        if (target.scale !== undefined) {
          sets.push({ element: ref.current, scale: target.scale });
        }
      },
    }),
    [ref],
  );
}

type Held = { id: ReturnType<typeof setTimeout>; timer: Timer; delay: number; run: () => void };

export function controlClock() {
  const held: Held[] = [];
  const realSet = globalThis.setTimeout;
  const realClear = globalThis.clearTimeout;
  vi.spyOn(globalThis, 'setTimeout').mockImplementation((handler, delay, ...args: unknown[]) => {
    const timer = typeof handler === 'function' ? timerOf(handler) : null;
    if (typeof handler === 'function' && timer !== null && delay !== undefined) {
      const id = realSet(() => {}, MAX_DELAY);
      held.push({
        id,
        timer,
        delay,
        run: () => {
          Reflect.apply(handler, undefined, args);
        },
      });
      return id;
    }
    return realSet(handler, delay, ...args);
  });
  vi.spyOn(globalThis, 'clearTimeout').mockImplementation((id) => {
    const index = held.findIndex((entry) => entry.id === id);
    if (index >= 0) {
      held.splice(index, 1);
    }
    realClear(id);
  });
  return {
    pending: (timer: Timer) => held.filter((entry) => entry.timer === timer).length,
    delays: (timer: Timer) =>
      held.filter((entry) => entry.timer === timer).map((entry) => entry.delay),
    fire: (timer: Timer) => {
      const due = held.filter((entry) => entry.timer === timer);
      act(() => {
        for (const entry of due) {
          entry.run();
        }
      });
    },
  };
}

export function stubMotion({ reduced = false }: { reduced?: boolean } = {}) {
  pulses.length = 0;
  sets.length = 0;
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: reduced && query.includes('prefers-reduced-motion'),
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
  Object.defineProperty(Element.prototype, 'animate', { configurable: true, value: () => {} });
}

export function restoreMotion() {
  Reflect.deleteProperty(Element.prototype, 'animate');
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
}
