import type { ReactNode } from 'react';

export function FormActions({ note, children }: { note?: ReactNode; children: ReactNode }) {
  return (
    <div className="form-actions">
      {note}
      <div>{children}</div>
    </div>
  );
}
