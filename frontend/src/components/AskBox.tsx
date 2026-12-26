import type { ReactNode } from 'react';

export function AskBox({
  title,
  actions,
  children,
}: {
  title: string;
  actions: ReactNode;
  children: ReactNode;
}) {
  return (
    <section className="ask-box" aria-label={title}>
      <div>
        <h2>{title}</h2>
        <p>{children}</p>
      </div>
      <Actions>{actions}</Actions>
    </section>
  );
}

export function Actions({ children }: { children: ReactNode }) {
  return <div className="actions">{children}</div>;
}
