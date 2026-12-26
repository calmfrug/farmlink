import type { ReactNode } from 'react';
import { PageHeader } from './PageHeader';

export function AccountCard({
  title,
  titleId,
  children,
}: {
  title: string;
  titleId?: string;
  children: ReactNode;
}) {
  return (
    <div className="card account-card">
      <PageHeader title={title} titleId={titleId} />
      {children}
    </div>
  );
}
