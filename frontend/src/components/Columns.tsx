import type { ReactNode } from 'react';

export function Columns({ side, children }: { side: ReactNode; children: ReactNode }) {
  return (
    <div className="columns">
      <div>{children}</div>
      <div>{side}</div>
    </div>
  );
}
