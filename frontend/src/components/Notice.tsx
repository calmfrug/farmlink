import type { ReactNode } from 'react';

export function Notice({
  tone,
  role,
  children,
}: {
  tone: 'success' | 'danger' | 'neutral';
  role?: 'alert';
  children: ReactNode;
}) {
  return (
    <p className={`notice notice-${tone}`} role={role}>
      {children}
    </p>
  );
}
