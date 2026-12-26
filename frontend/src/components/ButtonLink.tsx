import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';

export function ButtonLink({
  to,
  variant = 'primary',
  children,
}: {
  to: string;
  variant?: 'primary' | 'secondary';
  children: ReactNode;
}) {
  return (
    <Link
      to={to}
      className={variant === 'primary' ? 'button-link button-link-primary' : 'button-link'}
    >
      {children}
    </Link>
  );
}
