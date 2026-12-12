import { createContext, useContext, type ReactNode } from 'react';

export type ToastTone = 'info' | 'error';
export type ToastApi = { show: (message: string, tone?: ToastTone) => void };

const ToastContext = createContext<ToastApi | null>(null);

export function ToastProvider({ children }: { children: ReactNode }) {
  return <ToastContext.Provider value={{ show: () => {} }}>{children}</ToastContext.Provider>;
}

export function useToast(): ToastApi {
  const api = useContext(ToastContext);
  if (api === null) {
    throw new Error('useToast는 ToastProvider 안에서만 쓴다.');
  }
  return api;
}
