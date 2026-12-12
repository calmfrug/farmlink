import type { ReactNode } from 'react';

export function GlassBar({ children }: { children: ReactNode }) {
  return (
    <header className="glass sticky top-0 z-30 flex h-16 items-center justify-between rounded-none border-b px-6">
      {children}
    </header>
  );
}
