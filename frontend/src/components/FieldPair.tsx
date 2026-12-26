import type { ReactNode } from 'react';

export function FieldPair({ children }: { children: ReactNode }) {
  return <div className="field-pair">{children}</div>;
}

export function FieldTriple({ children }: { children: ReactNode }) {
  return <div className="field-triple">{children}</div>;
}
