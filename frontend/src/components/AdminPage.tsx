import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { PageHeader } from './PageHeader';

export function AdminPage({
  title,
  badge,
  backTo,
  description,
  action,
  children,
}: {
  title: string;
  badge?: ReactNode;
  backTo?: string;
  description?: string;
  action?: ReactNode;
  children: ReactNode;
}) {
  return (
    <div className="admin-page">
      <header>
        {backTo !== undefined && <Link to={backTo}>목록으로</Link>}
        <PageHeader title={title} badge={badge} description={description} action={action} />
      </header>
      {children}
    </div>
  );
}

export function CardPair({ children }: { children: ReactNode }) {
  return <div className="card-pair">{children}</div>;
}
