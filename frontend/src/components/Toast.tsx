import { createContext, useContext, useMemo, type ReactNode } from 'react';
import { Snackbar, SnackbarProvider, useSnackbarAdapter } from '../../seed-design/ui/snackbar';

export type ToastTone = 'success' | 'error';
export type ToastApi = { show: (message: string, tone?: ToastTone) => void };

const VARIANT = { success: 'positive', error: 'critical' } as const;

const ToastContext = createContext<ToastApi | null>(null);

function ToastBridge({ children }: { children: ReactNode }) {
  const { create } = useSnackbarAdapter();
  const api = useMemo<ToastApi>(
    () => ({
      show: (message, tone = 'success') =>
        create({
          render: () => (
            <Snackbar
              variant={VARIANT[tone]}
              message={message}
              {...(tone === 'error' ? { role: 'alert' } : {})}
            />
          ),
        }),
    }),
    [create],
  );
  return <ToastContext.Provider value={api}>{children}</ToastContext.Provider>;
}

export function ToastProvider({ children }: { children: ReactNode }) {
  return (
    <SnackbarProvider strategy="queued">
      <ToastBridge>{children}</ToastBridge>
    </SnackbarProvider>
  );
}

export function useToast(): ToastApi {
  const api = useContext(ToastContext);
  if (api === null) {
    throw new Error('useToast는 ToastProvider 안에서만 쓴다.');
  }
  return api;
}
