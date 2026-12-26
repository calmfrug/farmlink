import type { ReactNode } from 'react';

export function Card({
  title,
  label = title,
  children,
}: {
  title?: string;
  label?: string;
  children: ReactNode;
}) {
  if (label === undefined) {
    return <div className="card">{children}</div>;
  }
  return (
    <section className="card" aria-label={label}>
      {title !== undefined && <h2>{title}</h2>}
      {children}
    </section>
  );
}
