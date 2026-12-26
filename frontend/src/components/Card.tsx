import { useId, type ReactNode } from 'react';

export function Card({ title, children }: { title?: string; children: ReactNode }) {
  const id = useId();
  if (title === undefined) {
    return <div className="card">{children}</div>;
  }
  return (
    <section className="card" aria-labelledby={id}>
      <h2 id={id}>{title}</h2>
      {children}
    </section>
  );
}
