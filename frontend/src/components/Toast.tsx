import { ToastViewport, useToast as useAstryxToast } from '@astryxdesign/core/Toast';
import { createContext, useContext, useMemo, useRef, type ReactNode } from 'react';

export type ToastTone = 'success' | 'error';
export type ToastApi = { show: (message: string, tone?: ToastTone) => void };

const TYPE = { success: 'info', error: 'error' } as const;
const DURATION_MS = 4000;

const ToastContext = createContext<ToastApi | null>(null);

function ToastQueue({ children }: { children: ReactNode }) {
  const showToast = useAstryxToast();
  const waiting = useRef<{ message: string; tone: ToastTone }[]>([]);
  const showing = useRef(false);
  const api = useMemo<ToastApi>(() => {
    function next(): void {
      const head = waiting.current.shift();
      if (head === undefined) {
        showing.current = false;
        return;
      }
      showing.current = true;
      showToast({
        body: head.message,
        type: TYPE[head.tone],
        isAutoHide: true,
        autoHideDuration: DURATION_MS,
        onHide: next,
      });
    }
    return {
      show: (message, tone = 'success') => {
        waiting.current.push({ message, tone });
        if (!showing.current) {
          next();
        }
      },
    };
  }, [showToast]);
  return <ToastContext.Provider value={api}>{children}</ToastContext.Provider>;
}

export function ToastProvider({ children }: { children: ReactNode }) {
  return (
    <ToastViewport maxVisible={1}>
      <ToastQueue>{children}</ToastQueue>
    </ToastViewport>
  );
}

export function useToast(): ToastApi {
  const api = useContext(ToastContext);
  if (api === null) {
    throw new Error('useToast는 ToastProvider 안에서만 쓴다.');
  }
  return api;
}
