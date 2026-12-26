import type { ReactNode } from 'react';

export function Columns({ side, children }: { side: ReactNode; children: ReactNode }) {
  return (
    <div className="columns">
      <div>{children}</div>
      <div>{side}</div>
    </div>
  );
}

export function SideFirst({ side, children }: { side: ReactNode; children: ReactNode }) {
  return (
    <div className={side ? 'side-first' : undefined}>
      {side}
      {children}
    </div>
  );
}
