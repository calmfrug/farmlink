import type { ReactNode } from 'react';

type PageHeaderProps = {
  title: string;
  titleId?: string;
  badge?: ReactNode;
  badgeAbove?: boolean;
  description?: string;
  action?: ReactNode;
};

export function PageHeader({
  title,
  titleId,
  badge,
  badgeAbove = false,
  description,
  action,
}: PageHeaderProps) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-4">
      <div>
        <div className={badgeAbove ? 'flex flex-col items-start gap-2' : 'flex items-center gap-3'}>
          {badgeAbove && badge}
          <h1 id={titleId} className="text-[26px] font-bold leading-[35px] text-fg-neutral">
            {title}
          </h1>
          {!badgeAbove && badge}
        </div>
        {description !== undefined && (
          <p className="mt-1 text-base text-fg-neutral-muted">{description}</p>
        )}
      </div>
      {action}
    </div>
  );
}
