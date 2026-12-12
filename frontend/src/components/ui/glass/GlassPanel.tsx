import type { ReactNode } from 'react';

export function GlassPanel({
  className = '',
  children,
}: {
  className?: string;
  children: ReactNode;
}) {
  return <aside className={`glass rounded-3xl p-4 ${className}`.trim()}>{children}</aside>;
}
