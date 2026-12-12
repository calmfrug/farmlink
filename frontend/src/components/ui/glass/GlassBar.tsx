import type { ReactNode } from 'react';

type GlassBarProps = { variant?: 'top' | 'filter'; children: ReactNode };

export function GlassBar({ variant = 'top', children }: GlassBarProps) {
  if (variant === 'filter') {
    return (
      <div className="glass sticky top-20 z-20 flex flex-wrap items-center gap-2 rounded-3xl px-5 py-4">
        {children}
      </div>
    );
  }
  return (
    <header className="glass sticky top-0 z-30 flex h-16 items-center justify-between rounded-none border-b px-6">
      {children}
    </header>
  );
}
