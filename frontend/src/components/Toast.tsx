import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import { GlassToast, type ToastTone } from './ui/glass/GlassToast';

export type { ToastTone } from './ui/glass/GlassToast';
export type ToastApi = { show: (message: string, tone?: ToastTone) => void };

const MAX_TOASTS = 3;
const AUTO_CLOSE_MS = 5_000;

type ToastItem = { id: number; message: string; tone: ToastTone };

const ToastContext = createContext<ToastApi | null>(null);

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([]);
  const nextId = useRef(0);

  const show = useCallback((message: string, tone: ToastTone = 'info') => {
    nextId.current += 1;
    const toast = { id: nextId.current, message, tone };
    setToasts((current) => [...current, toast].slice(-MAX_TOASTS));
  }, []);

  const close = useCallback((id: number) => {
    setToasts((current) => current.filter((toast) => toast.id !== id));
  }, []);

  return (
    <ToastContext.Provider value={{ show }}>
      {children}
      <div aria-live="polite" className="fixed bottom-6 right-6 z-50 flex flex-col gap-2">
        {toasts.map((toast) => (
          <TimedToast key={toast.id} toast={toast} onClose={close} />
        ))}
      </div>
    </ToastContext.Provider>
  );
}

function TimedToast({ toast, onClose }: { toast: ToastItem; onClose: (id: number) => void }) {
  useEffect(() => {
    const timer = setTimeout(() => onClose(toast.id), AUTO_CLOSE_MS);
    return () => clearTimeout(timer);
  }, [toast.id, onClose]);

  return <GlassToast message={toast.message} tone={toast.tone} onClose={() => onClose(toast.id)} />;
}

export function useToast(): ToastApi {
  const api = useContext(ToastContext);
  if (api === null) {
    throw new Error('useToast는 ToastProvider 안에서만 쓴다.');
  }
  return api;
}
