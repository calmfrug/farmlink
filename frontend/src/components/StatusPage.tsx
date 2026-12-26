import type { ReactNode } from 'react';
import { usePageTitle } from '../lib/pageTitle';
import { ButtonLink } from './ButtonLink';

export function StatusMessage({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="status-page">
      <h1>{title}</h1>
      {children}
    </div>
  );
}

export function StatusPage({
  title,
  link,
}: {
  title: string;
  link: { to: string; label: string };
}) {
  usePageTitle(title);
  return (
    <StatusMessage title={title}>
      <ButtonLink to={link.to} variant="secondary">
        {link.label}
      </ButtonLink>
    </StatusMessage>
  );
}
